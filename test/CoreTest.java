package app.solominer;

import java.math.BigInteger;

public class CoreTest {
    // Builds a minimal non-witness coinbase paying two outputs, and checks it the way a job would.
    static Payout payoutOf(byte[] userScript, long userVal, byte[] otherScript, long otherVal) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        le(o, 1, 4);                              // version
        o.write(1);                               // one input
        for (int i = 0; i < 32; i++) o.write(0);  // prevout hash
        le(o, 0xffffffffL, 4);                    // prevout index
        byte[] sig = {0x03, 0x10, 0x20, 0x30};    // scriptSig (content irrelevant to the reader)
        o.write(sig.length); o.write(sig, 0, sig.length);
        le(o, 0xffffffffL, 4);                    // sequence
        o.write(2);                               // two outputs
        le(o, userVal, 8); o.write(userScript.length); o.write(userScript, 0, userScript.length);
        le(o, otherVal, 8); o.write(otherScript.length); o.write(otherScript, 0, otherScript.length);
        le(o, 0, 4);                              // lock time
        return Payout.check(o.toByteArray(), userScript);
    }

    static void le(java.io.ByteArrayOutputStream o, long v, int n) {
        for (int i = 0; i < n; i++) { o.write((int) (v & 0xff)); v >>= 8; }
    }

    // Builds a job with the given extranonce2 size; used to prove out-of-range sizes are rejected.
    static Job makeJobEn2(int en2Size) {
        String cb = "01000000010000000000000000000000000000000000000000000000000000000000000000ffffffff"
            + "0704ffff001d0104ffffffff0100f2052a0100000043410496b538e853519c726a2c91e61ec11600ae1390813a627c"
            + "66fb8be7947be63c52da7589379515d4e0a604f8141781e62294721166bf621e73a82cbf2342c858eeac00000000";
        String prev = "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f";
        StringBuilder sp = new StringBuilder();
        for (int i = 7; i >= 0; i--) sp.append(prev, 8 * i, 8 * i + 8);
        return new Job("j", sp.toString(), cb.substring(0, 90), cb.substring(90), new String[0],
            "00000001", "1d00ffff", "4966bc61", "aabbccdd", en2Size, 1.0, null);
    }

    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) System.exit(1);
    }

    public static void main(String[] a) {
        // Block 1 of the Bitcoin chain, fed through the Stratum path.
        String cb = "01000000010000000000000000000000000000000000000000000000000000000000000000ffffffff0704ffff001d0104ffffffff0100f2052a0100000043410496b538e853519c726a2c91e61ec11600ae1390813a627c66fb8be7947be63c52da7589379515d4e0a604f8141781e62294721166bf621e73a82cbf2342c858eeac00000000";
        check(Job.hex(Job.reverse(Sha256.sha256d(Job.unhex(cb)))).equals("0e3e2357e806b6cdb1f70b54c3a3a17b6714ee1f0e68bebb44a74b1efd512098"), "coinbase txid");
        String prevDisplay = "000000000019d6689c085ae165831e934ff763ae46a2a6c172b3f1b60a8ce26f";
        // Stratum sends the previous hash as 8 words; in display order they are simply listed last-to-first.
        StringBuilder sp = new StringBuilder();
        for (int i = 7; i >= 0; i--) sp.append(prevDisplay, 8 * i, 8 * i + 8);
        int cut = 90; // split the coinbase: coinb1 | extranonce1(4) | extranonce2(4) | coinb2
        Job j = new Job("j1", sp.toString(), cb.substring(0, cut), cb.substring(cut + 16), new String[0],
            "00000001", "1d00ffff", "4966bc61", cb.substring(cut, cut + 8), 4, 1.0, null);
        byte[] h76 = j.header76(Job.unhex(cb.substring(cut + 8, cut + 16)));
        check(Job.hex(h76).equals("010000006fe28c0ab6f1b372c1a6a246ae63f74f931e8365e15a089c68d6190000000000982051fd1e4ba744bbbe680e1fee14677ba1a3c3540bf7b1cdb606e857233e0e61bc6649ffff001d"), "header bytes");
        int nonce = (int) 2573394689L;
        Hasher hs = new Hasher();
        hs.setHeader(h76);
        int at = hs.scan(nonce - 50000, 60000);
        // an earlier 16-zero-bit candidate may show up first; walk forward until the real nonce
        int pos = nonce - 50000;
        while (at >= 0 && pos + at != nonce) { pos += at + 1; at = hs.scan(pos, nonce - pos + 10); }
        check(at >= 0 && pos + at == nonce, "scan finds the block-1 nonce");
        BigInteger num = hs.hashNumber();
        check(String.format("%064x", num).equals("00000000839a8e6886ab5951d76f411475428afc90947ee320161bbf18eb6048"), "block hash");
        check(num.compareTo(j.netTarget) <= 0 && num.compareTo(j.shareTarget) <= 0, "meets target");
        check(Math.abs(j.netDiff - 1.0) < 1e-9, "difficulty 1");
        check(String.format("%08x", nonce).equals("9962e301"), "nonce hex");

        // address -> output script, against the published BIP-173 / BIP-350 vectors and two classic addresses
        check(Job.hex(AddressValidator.script("BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4")).equals("0014751e76e8199196d454941c45d1b3a323f1433bd6"), "script p2wpkh");
        check(Job.hex(AddressValidator.script("bc1qrp33g0q5c5txsp9arysrx4k6zdkfs4nce4xj0gdcccefvpysxf3qccfmv3")).equals("00201863143c14c5166804bd19203356da136c985678cd4d27a1b8c6329604903262"), "script p2wsh");
        check(Job.hex(AddressValidator.script("bc1p0xlxvlhemja6c4dqv22uapctqupfhlxm9h8z3k2e72q4k9hcz7vqzk5jj0")).equals("512079be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"), "script taproot");
        check(Job.hex(AddressValidator.script("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa")).equals("76a91462e907b15cbf27d5425399ebf6f0fb50ebb88f1888ac"), "script p2pkh");
        check(Job.hex(AddressValidator.script("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy")).equals("a914b472a266d0bd89c13706a4132ccfb16f7c3b9fcb87"), "script p2sh");

        // reward destination, read from the real coinbase of block 1 (50 BTC to one output)
        byte[] cbBytes = Job.unhex(cb);
        byte[] realScript = Job.unhex(cb.substring(cb.length() - 8 - 134, cb.length() - 8));
        Payout pay = Payout.check(cbBytes, realScript);
        check(pay.parsed && pay.total == 5000000000L && pay.toUser == 5000000000L && pay.share() == 1.0, "payout: block 1 pays its real recipient 100%");
        pay = Payout.check(cbBytes, AddressValidator.script("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"));
        check(pay.parsed && pay.total == 5000000000L && pay.toUser == 0 && !pay.paysUser(), "payout: another address gets 0");
        check(!Payout.check(java.util.Arrays.copyOf(cbBytes, cbBytes.length - 9), realScript).parsed, "payout: truncated transaction is not trusted");
        check(!Payout.check(new byte[10], realScript).parsed && !Payout.check(Job.unhex("0100000002" + cb.substring(10)), realScript).parsed, "payout: malformed transaction is not trusted");
        check(j.payout.parsed && j.payout.total == 5000000000L && j.payout.toUser == 0, "payout: computed for every job");

        // the mine/don't-mine policy: only a parsed coinbase that pays the user the bulk of the reward is accepted
        byte[] me = AddressValidator.script("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa");
        byte[] other = AddressValidator.script("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy");
        // the user's threshold comes from the pool fee they accept: 2% fee -> require >= 98%
        double need98 = 0.98, need50 = 0.5, needAll = 1.0;
        check(payoutOf(me, 100_000, me, 0).meets(need98), "policy: 100% to the user clears a 98% requirement");
        check(payoutOf(me, 98_000, other, 2_000).meets(need98), "policy: 98% (2% pool fee) clears a 98% requirement");
        check(!payoutOf(me, 97_000, other, 3_000).meets(need98), "policy: 97% is refused when 98% is required");
        check(!payoutOf(me, 100_000, me, 0).meets(1.0001), "policy: a stricter-than-possible requirement refuses everything");
        check(payoutOf(me, 100_000, me, 0).meets(needAll) && !payoutOf(me, 99_000, other, 1_000).meets(needAll),
            "policy: requiring the whole reward accepts 100% and refuses 99%");
        check(!payoutOf(me, 2_000, other, 98_000).meets(need50) && payoutOf(me, 2_000, other, 98_000).paysUser(),
            "policy: a 2% crumb is refused at 50%, even though it pays something");
        check(payoutOf(me, 51_000, other, 49_000).meets(need50) && !payoutOf(me, 49_000, other, 51_000).meets(need50),
            "policy: a 50% threshold accepts 51% and refuses 49%");
        check(!Payout.check(new byte[10], me).meets(0), "policy: an unreadable coinbase is refused even at threshold 0 (fail closed)");

        // a job with an out-of-range extranonce2 size is rejected before anything is allocated from it
        boolean rejectedBig = false, rejectedNeg = false;
        try { makeJobEn2(2_000_000_000); } catch (RuntimeException e) { rejectedBig = true; }
        try { makeJobEn2(-1); } catch (RuntimeException e) { rejectedNeg = true; }
        check(rejectedBig, "DoS guard: a huge extranonce2 size is rejected (no giant allocation)");
        check(rejectedNeg, "DoS guard: a negative extranonce2 size is rejected");
        check(makeJobEn2(8) != null && makeJobEn2(0) != null, "a normal extranonce2 size is accepted");

        // a pool message longer than the cap is cut off instead of exhausting memory
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 2_000_000; i++) huge.append('x'); // no newline: a malicious endless line
        boolean capped = false;
        try { app.solominer.StratumClient.readLine(new java.io.StringReader(huge.toString()), 1 << 20); }
        catch (java.io.IOException e) { capped = true; }
        check(capped, "DoS guard: an over-long pool message is rejected, not buffered");
        try {
            check("hello".equals(app.solominer.StratumClient.readLine(new java.io.StringReader("hello\nworld"), 1 << 20)),
                "DoS guard: a normal line is still read correctly");
        } catch (java.io.IOException e) { check(false, "DoS guard: normal line"); }

        // engine tuner: over a candidate set {1,2,3} it follows whichever lane mode is fastest on the
        // core it runs on, and switches when another mode starts winning. Times below make a given mode win.
        MiningLoop.Tuner tn = new MiningLoop.Tuner(new int[] {1, 2, 3});
        boolean sampledTwo = false, sampledThree = false;
        for (int i = 0; i < MiningLoop.Tuner.EPOCH; i++) {
            int v = tn.lanes();
            if (i < tn.sample) { sampledTwo |= v == 2; sampledThree |= v == 3; }
            tn.record(v == 2 ? 900 : 1000); // 2-lane fastest
        }
        check(sampledTwo && sampledThree, "tuner samples every variant in the set");
        check(tn.bestLanes() == 2, "tuner picks the fastest variant");
        for (int i = 0; i < 2 * MiningLoop.Tuner.EPOCH; i++) { int v = tn.lanes(); tn.record(v == 3 ? 800 : 1000); }
        check(tn.bestLanes() == 3, "tuner switches when another variant wins");
        for (int i = 0; i < 2 * MiningLoop.Tuner.EPOCH; i++) { int v = tn.lanes(); tn.record(v == 1 ? 700 : 1000); }
        check(tn.bestLanes() == 1, "tuner falls back to single lane when it is fastest");

        // a thread with only one candidate needs no tuner at all
        check(MiningLoop.laneCandidates().length >= 1, "lane candidate set is never empty");

        check(AddressValidator.isValid("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"), "p2pkh ok");
        check(!AddressValidator.isValid("1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNb"), "p2pkh typo");
        check(AddressValidator.isValid("3J98t1WpEZ73CNmQviecrnyiWrnqRhWNLy"), "p2sh ok");
        check(AddressValidator.isValid("bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq"), "bech32 ok");
        check(!AddressValidator.isValid("bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdx"), "bech32 typo");
        check(AddressValidator.isValid("bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr"), "taproot ok");
        check(!AddressValidator.isValid("tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx"), "testnet rejected");

    }
}
