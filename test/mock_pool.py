#!/usr/bin/env python3
"""Mock Stratum pool. Builds real-format coinbase transactions, validates every submitted share
independently with hashlib the way a real pool does, and drives the client through: difficulty
changes, new jobs, a job that pays someone else, a job that splits the reward, garbage input,
a dropped connection, a rejected share and a 'block found' case. Writes a JSON report."""
import hashlib, json, os, select, socket, sys, time

PORT, ADDRESS, REPORT = int(sys.argv[1]), sys.argv[2], sys.argv[3]
DIFF1 = 0xFFFF << 208
rep = dict(valid=0, invalid=0, stale=0, duplicate=0, low_difficulty=0, deliberately_rejected=0, blocks=0,
           handshakes=0, bad_username=0, suggest_difficulty=None, en2_per_job={}, phases=[],
           worst_stale_latency_ms=0, mined_unpaid_job=0, payout_modes=[])

def dsha(b): return hashlib.sha256(hashlib.sha256(b).digest()).digest()
def rhex(n): return os.urandom(n).hex()

def address_script(a):
    """bech32 address -> output script (independent of the app's own decoder)."""
    charset = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    d = [charset.index(c) for c in a.lower()[3:]]
    acc = bits = 0; prog = []
    for v in d[1:-6]:
        acc = (acc << 5) | v; bits += 5
        if bits >= 8: bits -= 8; prog.append((acc >> bits) & 0xff)
    return bytes([0 if d[0] == 0 else 0x50 + d[0], len(prog)]) + bytes(prog)

USER, OTHER = address_script(ADDRESS), bytes([0, 20]) + os.urandom(20)

def output(value, script): return value.to_bytes(8, "little") + bytes([len(script)]) + script

class Job:
    n = 0
    def __init__(self, diff, nbits, pay, en1, en2size):
        Job.n += 1
        self.id = "job%x" % Job.n
        self.prev = rhex(32)
        reward = 312500000 + int.from_bytes(os.urandom(3), "little")
        fee = reward * 2 // 100
        outs = {"user": [(reward, USER)], "other": [(reward, OTHER)],
                "split": [(reward - fee, USER), (fee, OTHER)]}[pay]
        outs.append((0, bytes.fromhex("6a24aa21a9ed") + os.urandom(32)))      # witness commitment
        en_len = len(en1) // 2 + en2size
        tag = b"/mock pool/"
        sig_len = 4 + 1 + en_len + 1 + len(tag)
        head = bytes.fromhex("01000000" + "01" + "00" * 32 + "ffffffff") + bytes([sig_len]) \
               + bytes([3]) + (900000 + Job.n).to_bytes(3, "little") + bytes([en_len])
        tail = bytes([len(tag)]) + tag + bytes.fromhex("ffffffff") + bytes([len(outs)]) \
               + b"".join(output(v, s) for v, s in outs) + bytes(4)
        self.cb1, self.cb2 = head.hex(), tail.hex()
        self.branches = [rhex(32) for _ in range(Job.n % 5)]
        self.version, self.nbits, self.ntime = "20000000", nbits, "%08x" % int(time.time())
        self.diff, self.pay, self.seen = diff, pay, set()
        rep["payout_modes"].append(pay)
    def notify(self, clean=True):
        return dict(id=None, method="mining.notify", params=[self.id, self.prev, self.cb1, self.cb2,
                    self.branches, self.version, self.nbits, self.ntime, clean])
    def check(self, en1, en2, ntime, nonce):
        """Classic pool-side validation: assemble big-endian words, then reverse every 4 bytes."""
        root = dsha(bytes.fromhex(self.cb1 + en1 + en2 + self.cb2))
        for b in self.branches: root = dsha(root + bytes.fromhex(b))
        be = bytes.fromhex(self.version + self.prev) + b"".join(root[i:i+4][::-1] for i in range(0, 32, 4)) \
             + bytes.fromhex(ntime + self.nbits + nonce)
        header = b"".join(be[i:i+4][::-1] for i in range(0, 80, 4))
        value = int.from_bytes(dsha(header), "little")
        exp, mant = int(self.nbits[:2], 16), int(self.nbits[2:], 16)
        return value, value <= int(DIFF1 / self.diff), value <= mant << (8 * (exp - 3))

class Conn:
    def __init__(self, sock): self.s, self.buf = sock, b""
    def send(self, o): self.s.sendall((json.dumps(o) + "\n").encode())
    def raw(self, b): self.s.sendall(b)
    def line(self, timeout=None):
        """Next JSON message, or None on timeout / closed connection."""
        end = None if timeout is None else time.time() + timeout
        while b"\n" not in self.buf:
            left = None if end is None else end - time.time()
            if left is not None and left <= 0: return None
            if not select.select([self.s], [], [], left)[0]: return None
            data = self.s.recv(65536)
            if not data: return None
            self.buf += data
        raw, self.buf = self.buf.split(b"\n", 1)
        return json.loads(raw)

def serve(sock, en1, en2size, script):
    c = Conn(sock)
    jobs, state = {}, dict(cur=None, switched=None, step=0)
    def start():
        """Send the job of the current step; jobs that pay someone else get 3 s and must stay untouched."""
        while True:
            diff, want, nbits, action, pay = script[state["step"]]
            job = Job(diff, nbits, pay, en1, en2size)
            if state["cur"]: state["switched"] = time.time()
            c.send(dict(id=None, method="mining.set_difficulty", params=[diff]))
            jobs[job.id] = job; state["cur"] = job
            c.send(job.notify())
            if action != "wait3": return
            end = time.time() + 3
            while time.time() < end:
                m = c.line(end - time.time())
                if m and m.get("method") == "mining.submit":
                    if m["params"][1] == job.id: rep["mined_unpaid_job"] += 1
                    c.send(dict(id=m["id"], result=False, error=[21, "stale", None]))
            rep["phases"].append("%s: paid someone else, shares received for it: %d" % (job.id, rep["mined_unpaid_job"]))
            state["step"] += 1
    while True:
        m = c.line()
        if m is None: return
        meth, p = m.get("method"), m.get("params", [])
        if meth == "mining.subscribe":
            c.send(dict(id=m["id"], result=[[["mining.set_difficulty", "1"], ["mining.notify", "1"]], en1, en2size], error=None))
        elif meth == "mining.authorize":
            rep["handshakes"] += 1
            if p[0] != ADDRESS: rep["bad_username"] += 1
            c.send(dict(id=m["id"], result=True, error=None))
            start()
        elif meth == "mining.suggest_difficulty":
            rep["suggest_difficulty"] = p[0]
            c.send(dict(id=m["id"], result=True, error=None))
        elif meth == "mining.submit":
            user, jid, en2, ntime, nonce = p
            cur = state["cur"]
            job, ok, err = jobs.get(jid), False, None
            if job is None or len(en2) != 2 * en2size or len(nonce) != 8: rep["invalid"] += 1; err = "malformed"
            elif job is not cur:
                rep["stale"] += 1; err = "stale"
                rep["worst_stale_latency_ms"] = max(rep["worst_stale_latency_ms"], int((time.time() - state["switched"]) * 1000))
            elif (en2, nonce) in job.seen: rep["duplicate"] += 1; err = "duplicate"
            else:
                job.seen.add((en2, nonce))
                value, share_ok, block = job.check(en1, en2, ntime, nonce)
                if not share_ok and not block: rep["low_difficulty"] += 1; err = "low difficulty"
                else:
                    ok = True; rep["valid"] += 1; rep["blocks"] += block
                    rep["en2_per_job"].setdefault(jid, set()).add(en2)
            want, action = script[state["step"]][1], script[state["step"]][3]
            if ok and len(cur.seen) >= want:
                rep["phases"].append("%s: %d shares at difficulty %g, reward to: %s" % (cur.id, len(cur.seen), cur.diff, cur.pay))
                c.send(dict(id=m["id"], result=True, error=None))
                if action == "reject_next":
                    nxt = c.line()
                    rep["deliberately_rejected"] += 1
                    c.send(dict(id=nxt["id"], result=None, error=[23, "low difficulty share", None]))
                if action == "garbage_then_drop":
                    c.raw(b"this is not json\n{\"id\":null,\"method\":\"client.show_message\",\"params\":[\"hi\"]}\n{}\n")
                    time.sleep(0.5); sock.close(); return
                if action == "end": return
                state["step"] += 1
                start()
                continue
            c.send(dict(id=m["id"], result=ok, error=None if ok else [20, err, None]))

srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
srv.bind(("127.0.0.1", PORT)); srv.listen(2)
EASY, REAL = "1f00ffff", "1702c4e4"   # network target: trivially easy / realistic
# (share difficulty, shares wanted, nbits, what to do next, who the block pays)
c, _ = srv.accept()
serve(c, "a1b2c3d4", 4, [(0.0005, 6, REAL, "next", "user"), (0.0005, 0, REAL, "wait3", "other"),
                         (0.004, 4, REAL, "garbage_then_drop", "split")])
t = time.time(); c, _ = srv.accept(); rep["reconnect_seconds"] = round(time.time() - t, 1)
serve(c, "0badf00d77", 8, [(0.0005, 4, REAL, "reject_next", "user"), (0.0002, 3, EASY, "end", "user")])
rep["en2_per_job"] = {k: len(v) for k, v in rep["en2_per_job"].items()}
json.dump(rep, open(REPORT, "w"), indent=1)
time.sleep(1); c.close()
