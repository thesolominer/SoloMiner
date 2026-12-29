package app.solominer;

import java.math.BigInteger;

/**
 * The block screen and the record block: fields read from a job, the saved record block, its three
 * checks, its storage round trip, and an outside double SHA-256 check (run for real when python3 exists).
 */
public class BlockTest {
    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) System.exit(1);
    }

    static final String CB = "01000000010000000000000000000000000000000000000000000000000000000000000000ffffffff0704ffff001d0104ffffffff0100f2052a0100000043410496b538e853519c726a2c91e61ec11600ae1390813a627c66fb8be7947be63c52da7589379515d4e0a604f8141781e62294721166bf621e73a82cbf2342c858eeac00000000";
    static final String PREV = "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f";
    static final String HDR1 = "010000006fe28c0ab6f1b372c1a6a246ae63f74f931e8365e15a089c68d6190000000000982051fd1e4ba744bbbe680e1fee14677ba1a3c3540bf7b1cdb606e857233e0e61bc6649ffff001d01e36299";
    static final String HASH1 = "00000000839a8e6886ab5951d76f411475428afc90947ee320161bbf18eb6048";

    static String stratumPrev(String display) {
        StringBuilder sp = new StringBuilder();
        for (int i = 7; i >= 0; i--) sp.append(display, 8 * i, 8 * i + 8);
        return sp.toString();
    }

    static boolean contiguous(java.util.List<Dissector.Field> fs, int total) {
        int at = 0;
        for (Dissector.Field f : fs) { if (f.off != at || f.len <= 0) return false; at += f.len; }
        return at == total;
    }

    public static void main(String[] a) throws Exception {
        int cut = 90;
        Job j = new Job("j1", stratumPrev(PREV), CB.substring(0, cut), CB.substring(cut + 16), new String[0],
            "00000001", "1d00ffff", "4966bc61", CB.substring(cut, cut + 8), 4, 1.0, null);
        byte[] e2 = Job.unhex(CB.substring(cut + 8, cut + 16));
        byte[] realScript = Job.unhex(CB.substring(CB.length() - 8 - 134, CB.length() - 8));

        // fields of the block screen
        check(j.prevHashDisplay.equals(PREV), "job: previous block shown in explorer order");
        check(j.txMin() == 1 && j.txMax() == 1, "job: no merkle branches means only the reward transaction");
        check(j.ntimeSeconds() == 0x4966bc61L, "job: block time read from ntime");
        check(j.poolTag.equals(""), "job: block 1 has no readable pool signature");
        check(Job.subsidy(0) == 5000000000L && Job.subsidy(210000) == 2500000000L && Job.subsidy(840000) == 312500000L
            && Job.subsidy(64L * 210000) == 0, "subsidy halves every 210,000 blocks");

        // branch count -> transaction range
        Job j3 = new Job("j3", stratumPrev(PREV), CB.substring(0, cut), CB.substring(cut + 16),
            new String[]{PREV, PREV, PREV}, "00000001", "1d00ffff", "4966bc61", CB.substring(cut, cut + 8), 4, 1.0, null);
        check(j3.txMin() == 5 && j3.txMax() == 8, "job: three branches means 5 to 8 transactions");

        // a pool signature after the height push, between unreadable bytes
        String tag = Job.hex("/public-pool.io/".getBytes("US-ASCII"));
        String sig = "03b4b20d" + "00ff" + tag + "0102";
        String cbTag = "01000000010000000000000000000000000000000000000000000000000000000000000000ffffffff"
            + String.format("%02x", sig.length() / 2) + sig + "ffffffff0100f2052a01000000016a00000000";
        check(Job.poolTag(Job.unhex(cbTag)).equals("/public-pool.io/"), "job: pool signature read from the coinbase");
        check(Job.poolTag(new byte[3]).equals(""), "job: a broken coinbase gives an empty signature, no crash");

        // per-output view of the reward
        Payout p = Payout.check(Job.unhex(CB), realScript);
        check(p.values.length == 1 && p.values[0] == 5000000000L && p.mine[0] && !p.isData(0), "payout: outputs listed with the user's marked");
        Payout pd = Payout.check(Job.unhex(cbTag), realScript);
        check(pd.parsed && pd.values.length == 1 && pd.isData(0) && !pd.mine[0], "payout: an OP_RETURN output is shown as data");

        // the record block of block 1's winning nonce
        int nonce = (int) 2573394689L;
        BestBlock b = BestBlock.of(j, e2, nonce, 1.0);
        check(b.headerHex().equals(HDR1), "record block: header is the real block-1 header");
        check(b.hashHex().equals(HASH1), "record block: hash recomputed from the header");
        check(b.hashMatches(HASH1) && b.hashMatches(HASH1.toUpperCase()), "check 1: the hash comes from this header");
        check(!b.hashMatches("00" + HASH1.substring(2, 63) + "0") && !b.hashMatches(null), "check 1 fails for a different hash");
        check(b.merkleMatches(), "check 2: the header contains the reward transaction");
        check(b.paysTo(realScript), "check 3: the reward pays the right address");
        check(!b.paysTo(AddressValidator.script("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa")) && !b.paysTo(null), "check 3 fails for another address");
        check(b.prevHashDisplay().equals(PREV) && b.timeSeconds() == 0x4966bc61L, "record block: previous block and time read back");

        // the hash the mining loop stores must equal the one recomputed from the saved header
        Hasher hs = new Hasher();
        hs.setHeader(j.header76(e2));
        int at = hs.scan(nonce - 1000, 2000);
        check(at == 1000, "mining loop finds the nonce the record block was built from");
        check(String.format("%064x", hs.hashNumber()).equals(b.hashHex()), "stored record hash equals the header's hash");

        // tampering is caught
        byte[] badHeader = b.header.clone(); badHeader[0] ^= 1;
        BestBlock t1 = new BestBlock(badHeader, b.coinbase, b.branches, b.height, b.foundAt, b.diff);
        check(!t1.hashMatches(HASH1), "a changed header no longer matches the record hash");
        byte[] badCb = b.coinbase.clone(); badCb[badCb.length - 20] ^= 1;
        BestBlock t2 = new BestBlock(b.header, badCb, b.branches, b.height, b.foundAt, b.diff);
        check(!t2.merkleMatches(), "a changed reward transaction no longer fits the header");

        // with branches: the header still commits to the coinbase
        Job jb = new Job("jb", stratumPrev(PREV), CB.substring(0, cut), CB.substring(cut + 16),
            new String[]{HASH1, PREV}, "20000000", "1d00ffff", "4966bc61", CB.substring(cut, cut + 8), 4, 1.0, null);
        BestBlock bb = BestBlock.of(jb, e2, 12345, 2.5);
        check(bb.merkleMatches(), "check 2 holds with merkle branches");

        // storage round trip, and damaged text is refused
        BestBlock r = BestBlock.decode(bb.encode());
        check(r != null && r.headerHex().equals(bb.headerHex()) && r.merkleMatches() && r.branches.length == 2
            && r.foundAt == bb.foundAt && r.diff == 2.5, "record block survives being saved and loaded");
        BestBlock r0 = BestBlock.decode(b.encode());
        check(r0 != null && r0.branches.length == 0 && r0.hashHex().equals(HASH1), "a record block without branches round-trips");
        check(BestBlock.decode(null) == null && BestBlock.decode("") == null && BestBlock.decode("2|x") == null
            && BestBlock.decode(b.encode().replace('|', ':')) == null
            && BestBlock.decode(b.encode().substring(0, 50)) == null, "damaged saved text is ignored, not trusted");
        check(String.format(java.util.Locale.US, "%.1f", bb.bits()).equals("33.3"), "record bits computed like the app");

        // the external check: double SHA-256 of the header, as the CyberChef recipe does it, run in Python
        try {
            Process pr = new ProcessBuilder("python3", "-c",
                "import hashlib as h;b=bytes.fromhex('" + b.headerHex() + "');print(h.sha256(h.sha256(b).digest()).digest()[::-1].hex())")
                .redirectErrorStream(true).start();
            String outp = new String(pr.getInputStream().readAllBytes(), "UTF-8").trim();
            pr.waitFor();
            check(outp.equals(HASH1), "an outside tool computing double SHA-256 of the header gets the record hash");
        } catch (java.io.IOException e) {
            System.out.println("SKIP python3 not available");
        }

        // concurrency: records saved by many threads always pair a block with its own hash
        Stats.bestDiff = 0; Stats.bestEver = 0; Stats.bestBlock = null; Stats.runBlock = null;
        MiningLoop.Host host = new MiningLoop.Host() {
            public boolean running() { return true; }
            public boolean active(int i) { return true; }
            public void onBlock() { }
            public void onMilestone(int bits) { }
        };
        java.lang.reflect.Method rec = MiningLoop.class.getDeclaredMethod("record", MiningLoop.Host.class, Job.class, byte[].class,
            int.class, BigInteger.class, double.class);
        rec.setAccessible(true);
        Thread[] ts = new Thread[8];
        for (int t = 0; t < ts.length; t++) {
            final int seed = t;
            ts[t] = new Thread() {
                public void run() {
                    try {
                        for (int k = 0; k < 300; k++) {
                            int n = seed * 100000 + k;
                            BigInteger hash = new BigInteger(1, Job.reverse(Sha256.sha256d(BestBlock.of(j, e2, n, 1).header)));
                            double d = new java.math.BigDecimal(Job.DIFF1).divide(new java.math.BigDecimal(hash), 8, java.math.RoundingMode.DOWN).doubleValue();
                            if (d > Stats.bestDiff || d > Stats.bestEver) rec.invoke(null, host, j, e2, n, hash, d);
                        }
                    } catch (Exception ex) { throw new RuntimeException(ex); }
                }
            };
            ts[t].start();
        }
        for (Thread t : ts) t.join();
        check(Stats.bestBlock != null && Stats.bestBlock.hashMatches(Stats.bestEverHash) && Stats.bestBlock.diff == Stats.bestEver,
            "concurrent records: the saved block always matches the saved hash");
        check(Stats.runBlock != null && Stats.runBlock.diff == Stats.bestDiff, "concurrent records: run block matches the run best");

        // byte view: every byte belongs to exactly one field, in order, and the fields mean what they say
        java.util.List<Dissector.Field> hf = Dissector.header(b.header, false);
        check(contiguous(hf, 80), "byte view: header fields cover all 80 bytes in order");
        check(hf.get(1).value.equals(PREV) && hf.get(5).value.equals("2573394689") && hf.get(0).value.equals("0x00000001"),
            "byte view: header fields decode version, previous block and nonce");
        check(Dissector.header(b.header, true).get(5).valueKey.equals("nonce_searching"), "byte view: a live nonce is marked as being searched");
        java.util.List<Dissector.Field> cf = Dissector.coinbase(b.coinbase, -1, -1, -1, realScript);
        check(contiguous(cf, b.coinbase.length), "byte view: block-1 reward transaction fully covered");
        Dissector.Field out = null;
        for (Dissector.Field f : cf) if (f.key.equals("script")) out = f;
        check(out != null && out.mine && out.value.equals("P2PK") && "blk_out_you".equals(out.valueKey), "byte view: the user's output is marked");

        // a pool-style coinbase: height, tag, extranonce 1 and 2 inside the input script, then a P2WPKH and a commitment
        byte[] me = AddressValidator.script("bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq");
        String tagHex = Job.hex("/public-pool.io/".getBytes("US-ASCII"));
        String c1 = "02000000010000000000000000000000000000000000000000000000000000000000000000ffffffff"
            + String.format("%02x", 4 + 16 + 8 + 2) + "03b4b20d" + tagHex;
        String c2 = "abcd" + "ffffffff" + "02" + "40be402500000000" + String.format("%02x", me.length) + Job.hex(me)
            + "0000000000000000" + "266a24aa21a9ed" + "00000000000000000000000000000000000000000000000000000000000000000000" .substring(0, 64) + "00000000";
        Job jp = new Job("jp", stratumPrev(PREV), c1, c2, new String[0], "20000000", "17034219", "6765a2b1", "11223344", 4, 1.0, me);
        check(jp.payout.parsed && jp.payout.paysUser(), "byte view: test coinbase is a valid reward transaction");
        check(jp.poolTag.equals("/public-pool.io/"), "pool tag read from a pool-style coinbase");
        BestBlock pb = BestBlock.of(jp, Job.unhex("0000002a"), 7, 1);
        java.util.List<Dissector.Field> pf = Dissector.coinbase(pb.coinbase, pb.en1Off, pb.en1Len, pb.en2Len, me);
        check(contiguous(pf, pb.coinbase.length), "byte view: pool-style coinbase fully covered");
        StringBuilder keys = new StringBuilder();
        for (Dissector.Field f : pf) keys.append(f.key).append(' ');
        check(keys.toString().equals("txver incount prevout siglen height pooldata en1 en2 pooldata sequence outcount value scriptlen script value scriptlen commit locktime "),
            "byte view: fields in order: " + keys);
        check(pf.get(4).value.equals("#897,716") && pf.get(5).value.equals("/public-pool.io/") && pf.get(6).value.equals("11223344")
            && pf.get(7).value.equals("0000002a"), "byte view: height, pool tag and both extranonces decoded");
        check(pf.get(13).mine && pf.get(13).value.equals("P2WPKH") && !pf.get(16).mine && pf.get(16).value.equals("OP_RETURN"),
            "byte view: your output and the commitment told apart");
        check(BestBlock.decode(pb.encode()).en1Off == pb.en1Off && BestBlock.decode(pb.encode()).en2Len == 4, "extranonce positions are saved with the record");
        try { Dissector.coinbase(new byte[12], 0, 0, 0, me); check(false, "truncated coinbase must not dissect silently"); }
        catch (RuntimeException expected) { check(true, "byte view: a broken transaction is refused, not shown wrong"); }

        // review fixes: a 100% fee setting never allows a block that pays the user nothing
        byte[] other = AddressValidator.script("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa");
        Payout none = Payout.check(Job.unhex(CB), other);
        check(none.parsed && none.toUser == 0 && !none.meets(0.0), "policy: at a 100% fee setting a block paying you nothing is still refused");
        check(Payout.check(Job.unhex(CB), realScript).meets(0.0), "policy: at a 100% fee setting a block paying you is accepted");

        // review fixes: a broken new job stops the old one, and the screen knows which job is mined
        StratumClient sc = new StratumClient("127.0.0.1", 1, "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq", 0.98);
        java.lang.reflect.Method handle = StratumClient.class.getDeclaredMethod("handle", org.json.JSONObject.class);
        handle.setAccessible(true);
        String goodNotify = "{\"id\":null,\"method\":\"mining.notify\",\"params\":[\"j1\",\"" + stratumPrev(PREV) + "\",\""
            + c1 + "\",\"" + c2 + "\",[],\"20000000\",\"17034219\",\"6765a2b1\",true]}";
        handle.invoke(sc, new org.json.JSONObject("{\"id\":1,\"result\":[[],\"11223344\",4],\"error\":null}"));
        handle.invoke(sc, new org.json.JSONObject(goodNotify));
        check(sc.job != null && Stats.miningJob == sc.job && Stats.lastJob == sc.job, "a good job is mined and shown as mined");
        handle.invoke(sc, new org.json.JSONObject("{\"id\":null,\"method\":\"mining.notify\",\"params\":[\"j2\",\"zz\",\"00\"]}"));
        check(sc.job == null && Stats.miningJob == null && "st_bad_job".equals(Stats.status), "a broken job stops mining the old one");
        check(Stats.lastJob != null && Stats.lastJob.jobId.equals("j1"), "the screen still shows the last good job, marked as not mined");
        StratumClient sc2 = new StratumClient("127.0.0.1", 1, "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa", 0.0);  // even at a 100% fee
        handle.invoke(sc2, new org.json.JSONObject("{\"id\":1,\"result\":[[],\"11223344\",4],\"error\":null}"));
        handle.invoke(sc2, new org.json.JSONObject(goodNotify.replace("\"j1\"", "\"j3\"")));
        check(sc2.job == null && Stats.miningJob == null && Stats.lastJob.jobId.equals("j3") && "st_not_your_addr".equals(Stats.status),
            "a job paying someone else is shown but not mined");

        System.out.println("PASS block screen and record block");
    }
}
