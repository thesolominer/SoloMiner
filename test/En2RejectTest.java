package app.solominer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * End-to-end check of the protocol guard: a pool that advertises an out-of-range extranonce2 size must
 * cause the client to drop the connection, not mine on through it. A legal size must NOT drop it.
 * This exercises the real StratumClient read loop and its StratumError path, not just requireEn2Size().
 */
public class En2RejectTest {
    static final String ADDR = "bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq";

    public static void main(String[] args) throws Exception {
        boolean ok = true;
        ok &= scenario(999999, true,  "a pool advertising a huge extranonce2 size is dropped");
        ok &= scenario(0,      true,  "a pool advertising a zero extranonce2 size is dropped");
        ok &= scenario(4,      false, "a pool advertising a legal extranonce2 size is kept");
        System.out.println(ok ? "En2RejectTest OK" : "En2RejectTest FAILED");
        if (!ok) System.exit(1);
    }

    static boolean scenario(int en2size, boolean expectDrop, String msg) throws Exception {
        ServerSocket ss = new ServerSocket(0);
        ss.setSoTimeout(8000);
        StratumClient c = new StratumClient("127.0.0.1", ss.getLocalPort(), ADDR, 0.0);
        c.start();
        boolean dropped;
        try {
            Socket s = ss.accept();
            s.setSoTimeout(2500);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            OutputStream out = s.getOutputStream();
            in.readLine(); // the client's mining.subscribe
            // answer subscribe (id 1) with the extranonce2 size under test
            String reply = "{\"id\":1,\"result\":[[[\"mining.notify\",\"x\"]],\"abcd1234\"," + en2size + "],\"error\":null}\n";
            out.write(reply.getBytes("UTF-8"));
            out.flush();
            // a dropped client closes the socket (EOF); a kept client goes quiet waiting for work (read times out)
            dropped = false;
            try {
                int b;
                while ((b = in.read()) != -1) { /* drain the authorize/suggest lines already sent */ }
                dropped = true;
            } catch (SocketTimeoutException e) {
                dropped = false;
            }
        } finally {
            c.shutdown();
            ss.close();
        }
        boolean pass = dropped == expectDrop;
        System.out.println((pass ? "PASS " : "FAIL ") + msg);
        return pass;
    }
}
