#!/bin/bash
# Stops the app at random moments while it colors and saves, then checks that every safe action is still there,
# pixel for pixel. Install both debug apps first: ./gradlew installDebug installDebugAndroidTest
# Only for an emulator or a device without pictures. Usage: tools/force-stop-test.sh [rounds]
set -u
app=com.ndepetris.coloring
rounds=${1:-20}
failed=0
most_lost=0
RANDOM=4

run() { adb shell am instrument -w -e round "$1" -e durable "$2" -e class "$app.SavingTest#$3" "$app.test/androidx.test.runner.AndroidJUnitRunner"; }
# Only this round's lines. Clearing the log can leave old ones behind.
log() { adb logcat -d -s SavingTest:I | grep "round $round: "; }

for round in $(seq "$rounds"); do
    adb logcat -c
    run "$round" 0 colorUntilStopped > /dev/null 2>&1 &
    started=no
    for try in $(seq 300); do log | grep -q started && started=yes && break; sleep 0.2; done
    sleep "$((RANDOM % 5)).$((RANDOM % 10))"
    adb shell am force-stop "$app"
    wait
    last=$(log | grep completed | tail -1)
    completed=$(sed -E 's/.*: ([0-9]+) completed.*/\1/' <<< "${last:-: 0 completed}")
    durable=$(sed -E 's/.*, ([0-9]+) durable.*/\1/' <<< "${last:-, 0 durable}")
    result=$(run "$round" "$durable" checkAfterStop)
    kept=$(log | sed -nE 's/.*kept ([0-9]+),.*/\1/p' | tail -1)
    if [ $started = yes ] && grep -q "^OK" <<< "$result" && [ -n "$kept" ]; then
        lost=$((completed > kept ? completed - kept : 0))
        most_lost=$((lost > most_lost ? lost : most_lost))
        echo "Round $round: $completed finished, $durable safe, $kept kept, $lost lost"
    else
        failed=$((failed + 1))
        echo "Round $round FAILED with $completed finished and $durable safe (started: $started):"
        echo "$result"
    fi
done
echo "$rounds force-stops, $failed failed. At most $most_lost finished actions lost."
[ "$failed" = 0 ]
