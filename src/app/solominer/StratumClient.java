package app.solominer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicInteger;

import org.json.JSONArray;
import org.json.JSONObject;

/** Minimal Stratum V1 client: subscribes, authorizes with the wallet address, receives jobs, submits shares. */
final class StratumClient extends Thread {
    /** Current work, or null while disconnected. */
    volatile Job job;
    private final String host, user;
    private final byte[] userScript;
    private final int port;
    /** Smallest share of the block reward that must go to the user's address for a job to be mined. */
    private final double minShare;
    private volatile boolean stopped;
    private volatile Socket socket;
    private OutputStream out;
    private final AtomicInteger nextId = new AtomicInteger(100);
    private String extranonce1 = "";
    private int extranonce2Size = 4;
    private double difficulty = 1;

    StratumClient(String host, int port, String address, double minShare) {
        super("stratum");
        this.host = host;
        this.port = port;
        this.user = address; // the bare address, the form solo pools document for the user name
        this.userScript = AddressValidator.script(address);
        this.minShare = minShare;
        Stats.minShare = minShare;
    }

    void shutdown() {
        stopped = true;
        interrupt();
        closeQuietly();
    }

    private void closeQuietly() {
        Socket s = socket;
        if (s != null) try { s.close(); } catch (Exception ignored) { }
    }

    @Override public void run() {
        int wait = 5;
        while (!stopped) {
            try {
                Stats.status = "st_connecting_fmt"; Stats.statusArgs = new Object[]{host + ":" + port};
                Socket s = new Socket();
                socket = s;
                s.connect(new InetSocketAddress(host, port), 15000);
                s.setKeepAlive(true);
                s.setSoTimeout(5 * 60 * 1000); // pools send work far more often; silence means a dead link
                synchronized (this) { out = s.getOutputStream(); }
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                send("{\"id\":1,\"method\":\"mining.subscribe\",\"params\":[\"SoloMinerAndroid/1.0\"]}");
                send("{\"id\":2,\"method\":\"mining.authorize\",\"params\":[" + JSONObject.quote(user) + ",\"x\"]}");
                send("{\"id\":3,\"method\":\"mining.suggest_difficulty\",\"params\":[0.01]}");
                Stats.status = "st_connected"; Stats.statusArgs = null;
                String line;
                while (!stopped && (line = readLine(in, MAX_LINE)) != null) {
                    if (line.length() == 0) continue;
                    try {
                        handle(new JSONObject(line));
                        wait = 5;
                    } catch (StratumError se) {
                        // the server broke the protocol in a way we must not mine through — drop the link
                        Stats.status = "st_proto_error_fmt"; Stats.statusArgs = new Object[]{se.getMessage()};
                        break;
                    } catch (Exception e) {
                        // ignore a malformed or unexpected message, keep the connection
                    }
                }
            } catch (Exception e) {
                if (!stopped) { Stats.status = "st_no_conn_fmt"; Stats.statusArgs = new Object[]{e.getClass().getSimpleName()}; }
            }
            job = null;
            Stats.miningJob = null;
            synchronized (this) { out = null; }
            closeQuietly();
            if (stopped) break;
            try { Thread.sleep(wait * 1000L); } catch (InterruptedException e) { break; }
            wait = Math.min(wait * 2, 60);
        }
    }

    /** A single pool message is capped at this many characters; a server that sends more is dropped. */
    static final int MAX_LINE = 1 << 20; // 1 MB — far more than any real Stratum message

    /**
     * Reads one newline-terminated line, but never buffers more than max characters. A malicious
     * server that streams endless data with no newline is cut off instead of exhausting memory.
     * Returns null at end of stream, and throws when the cap is exceeded.
     */
    static String readLine(java.io.Reader in, int max) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') return sb.toString();
            if (c != '\r') sb.append((char) c);
            if (sb.length() > max) throw new java.io.IOException("pool message too long");
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private synchronized void send(String json) throws Exception {
        if (out == null) throw new java.io.IOException("not connected");
        out.write((json + "\n").getBytes("UTF-8"));
        out.flush();
    }

    void submit(Job j, String extranonce2Hex, String nonceHex) {
        try {
            JSONArray p = new JSONArray();
            p.put(user).put(j.jobId).put(extranonce2Hex).put(j.ntimeHex).put(nonceHex);
            JSONObject o = new JSONObject();
            o.put("id", nextId.getAndIncrement());
            o.put("method", "mining.submit");
            o.put("params", p);
            send(o.toString());
            Stats.submitted.incrementAndGet();
        } catch (Exception e) {
            closeQuietly(); // forces a reconnect
        }
    }

    /** Raised when the server breaks the Stratum protocol in a way we cannot safely mine through. */
    static final class StratumError extends Exception {
        StratumError(String m) { super(m); }
    }

    /**
     * Returns a server-supplied extranonce2 size only if it is in the legal range. An out-of-range value
     * is a protocol error: we neither mine with it (the server would reject every share) nor clamp it in
     * silence (that hides the fault and still produces work for the wrong size) — we reject and reconnect.
     * The upper bound also stops a malicious server from driving a huge per-thread allocation.
     */
    private static int requireEn2Size(int n) throws StratumError {
        if (n < 1 || n > 64) throw new StratumError("extranonce2 size " + n);
        return n;
    }

    private void handle(JSONObject o) throws Exception {
        String method = o.isNull("method") ? null : o.optString("method", null);
        if (method != null) {
            JSONArray p = o.optJSONArray("params");
            if (p == null) return;
            if (method.equals("mining.notify")) {
                Job j;
                try {
                    JSONArray br = p.getJSONArray(4);
                    String[] branches = new String[br.length()];
                    for (int i = 0; i < branches.length; i++) branches[i] = br.getString(i);
                    j = new Job(p.getString(0), p.getString(1), p.getString(2), p.getString(3), branches,
                        p.getString(5), p.getString(6), p.getString(7), extranonce1, extranonce2Size, difficulty, userScript);
                } catch (Exception broken) {
                    // a new job that cannot be read means the old one is probably stale: stop mining it and
                    // wait for the next good job, instead of hashing work the pool no longer wants
                    job = null;
                    Stats.miningJob = null;
                    Stats.status = "st_bad_job"; Stats.statusArgs = null;
                    return;
                }
                Job prev = Stats.lastJob;
                if (prev == null || prev.height != j.height) Stats.newBlockAt = System.currentTimeMillis();
                Stats.lastJob = j;
                Stats.jobs.incrementAndGet();
                Stats.poolDiff = difficulty;
                Stats.netDiff = j.netDiff;
                Stats.payout = j.payout;
                Stats.blockHeight = j.height;
                // mine only when we could read the coinbase AND it pays the user at least the share
                // the user agreed to; otherwise fail closed — do not work on a block we can't vouch for
                if (j.payout.meets(minShare)) {
                    job = j;
                    Stats.miningJob = j;
                    Stats.status = "st_mining"; Stats.statusArgs = null;
                } else {
                    job = null;
                    Stats.miningJob = null;
                    if (!j.payout.parsed) { Stats.status = "st_cant_verify"; Stats.statusArgs = null; }
                    else if (j.payout.toUser == 0) { Stats.status = "st_not_your_addr"; Stats.statusArgs = null; }
                    else {
                        Stats.status = "st_below_min_fmt";
                        Stats.statusArgs = new Object[]{
                            String.format(java.util.Locale.US, "%.1f", j.payout.share() * 100),
                            String.format(java.util.Locale.US, "%.1f", minShare * 100)};
                    }
                }
            } else if (method.equals("mining.set_difficulty")) {
                double d = p.getDouble(0);
                if (d > 0) difficulty = d;
            } else if (method.equals("mining.set_extranonce")) {
                extranonce1 = p.getString(0);
                extranonce2Size = requireEn2Size(p.getInt(1));
            }
            return;
        }
        int id = o.optInt("id", -1);
        boolean ok = !o.isNull("result") && o.optBoolean("result", !(o.opt("result") instanceof Boolean));
        if (id == 1) {
            JSONArray r = o.getJSONArray("result");
            extranonce1 = r.getString(1);
            extranonce2Size = requireEn2Size(r.getInt(2));
        } else if (id == 2) {
            if (!ok) { Stats.status = "st_addr_rejected"; Stats.statusArgs = null; }
        } else if (id >= 100) {
            if (ok) { Stats.accepted.incrementAndGet(); Stats.lastShareAt = System.currentTimeMillis(); } else Stats.rejected.incrementAndGet();
        }
    }
}
