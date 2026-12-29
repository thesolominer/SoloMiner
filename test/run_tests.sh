#!/bin/sh
# Off-device test suite. Needs: JDK, python3, clang+lld, qemu-user-static, libandroid-json-java, $ANDROID_JAR.
set -e
cd "$(dirname "$0")/.."
J=/usr/share/java/com.android.json.jar
ADDR=bc1qar0srrr7xfkvy5l643lydnw9re59gtzzwf5mdq
OUT=$(mktemp -d)
S=src/app/solominer
javac -nowarn -encoding UTF-8 -cp "$J:$ANDROID_JAR" -d "$OUT" $S/Sha256.java $S/Job.java $S/Hasher.java \
  $S/AddressValidator.java $S/Stats.java $S/Payout.java $S/StratumClient.java $S/MiningLoop.java $S/History.java $S/AutoTune.java $S/L.java $S/BestBlock.java $S/Dissector.java test/*.java
echo "== 1. known block + address checks";      java -cp "$OUT" app.solominer.CoreTest
echo "== 2. Java engine fuzz + benchmark";      java -cp "$OUT" app.solominer.FuzzTest
CF="-O3 -march=armv8-a+crypto -ffreestanding -fno-stack-protector -fno-unwind-tables -fno-asynchronous-unwind-tables -nostdlib -fuse-ld=lld"
echo "== 3. native engine (ARM64 under emulation)"
clang --target=aarch64-linux-gnu $CF -static -DSELFTEST native/solominer.c -o "$OUT/selftest"
qemu-aarch64-static "$OUT/selftest" && echo "PASS native finds the block-1 nonce"
clang --target=aarch64-linux-gnu $CF -fno-builtin -static test/native_fuzz.c -o "$OUT/nfuzz"
qemu-aarch64-static "$OUT/nfuzz"
echo "== 4. protocol end to end against the mock pool"
python3 test/mock_pool.py 34567 $ADDR "$OUT/report.json" & sleep 1
java -cp "$OUT:$J" app.solominer.PoolTest 34567 $ADDR "$OUT/report.json"
wait
python3 - "$OUT/report.json" <<'PY'
import json, sys
r = json.load(open(sys.argv[1])); print(json.dumps(r))
bad = r["invalid"] + r["stale"] + r["duplicate"] + r["low_difficulty"] + r["bad_username"] + r["mined_unpaid_job"]
ok = bad == 0 and r["valid"] >= 17 and r["handshakes"] == 2 and r["blocks"] >= 3 and sum(r["en2_per_job"].values()) >= 5
print("PASS pool accepted every share" if ok else "FAIL"); sys.exit(0 if ok else 1)
PY
echo "== 5. activity history";                  java -cp "$OUT:$ANDROID_JAR" app.solominer.HistoryTest
echo "== 6. protocol: a bad extranonce2 size drops the link"; java -cp "$OUT:$J" app.solominer.En2RejectTest
echo "== 6. no overlapping work (core level)"; java -cp "$OUT:$J" app.solominer.ThreadSafetyTest
echo "== 7. thread-count autotuner"; java -cp "$OUT" app.solominer.AutoTuneTest
echo "== 8. translations (all languages, all keys)"; java -cp "$OUT:$ANDROID_JAR" app.solominer.L10nTest
echo "== 9. block screen + record block proof"; java -cp "$OUT:$J" app.solominer.BlockTest
echo "ALL TESTS PASSED"
