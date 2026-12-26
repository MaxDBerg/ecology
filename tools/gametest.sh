#!/bin/sh
# Plays tests in the real game, on a hidden desktop, and prints what they measured.
#   tools/gametest.sh                          all tests
#   tools/gametest.sh HerdTest                 one of them
#   tools/gametest.sh WildTest:forest:12       a journey starting in another biome, with another seed
#   tools/gametest.sh PenTest:fence LifeTest:days    parts of a test
# Four play at a time. Each needs about 3 GB of memory. Pictures: build/run/<name>/screenshots. Full log: build/run-logs/<name>.txt.
cd "$(dirname "$0")/.." || exit 1
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$PWD/.gradle-home}"
[ $# -eq 0 ] && set -- HerdTest WildTest BaitTest PenTest:fence PenTest:breeding PenTest:pairs PenTest:village PenTest:calves AlarmTest:sheep AlarmTest:horses AlarmTest:ring AlarmTest:journey AlarmTest:graze AlarmTest:memory AlarmTest:reopen AlarmTest:show PenTest:stress LifeTest:start LifeTest:hills LifeTest:density LifeTest:empty LifeTest:days PackTest:sheep PackTest:pig PackTest:chicken PackTest:cow PackTest:horse PackTest:muskox PackTest:lone PackTest:peace PackTest:starve PackTest:reopen PackTest:balance CarcassTest:looks CarcassTest:kill CarcassTest:fox CarcassTest:danger
mkdir -p build/run-logs
# the worlds go to the temp folder on the SSD: written to a hard disk, saving them takes minutes
if [ ! -e build/run ]; then
	mkdir -p "$TEMP/ecology-tests"
	python -c "import _winapi, os; _winapi.CreateJunction(os.path.join(os.environ['TEMP'], 'ecology-tests'), os.path.abspath('build/run'))"
fi
./gradlew gametestClasses --console=plain > build/run-logs/compile.txt 2>&1 || { grep -A3 'error:' build/run-logs/compile.txt; exit 1; }

# already compiled above; the parallel runs must not do it again on top of each other
built="-x compileJava -x processResources -x compileClientJava -x processClientResources -x compileGametestJava -x processGametestResources"

play() {
	name=$(echo "$1" | tr : -)
	mkdir -p build/run-logs
	export ECOLOGY_TEST=$(echo "$1:" | cut -d: -f1) ECOLOGY_BIOME=$(echo "$1::" | cut -d: -f2) ECOLOGY_SEED=$(echo "$1::" | cut -d: -f3)
	[ -n "$ECOLOGY_BIOME" ] || unset ECOLOGY_BIOME
	[ -n "$ECOLOGY_SEED" ] || unset ECOLOGY_SEED
	# no daemon: a running one would open the game on the user's own desktop
	python tools/hidden.py 280 ".\\\\gradlew.bat --no-daemon runClientGameTest $built -PplayIn=$name --project-cache-dir build/run-cache/$name --console=plain > build\\run-logs\\$name.txt 2>&1"
	result=$?
	echo "== $1"
	grep -E 'herd test|^java.*(Error|Exception)|^Caused by|error:|went wrong|BUILD' "build/run-logs/$name.txt" | sed 's/.*herd test\] //' | cut -c1-240
	return $result
}

pids=
failed=0
for test in "$@"; do
	play "$test" &
	pids="$pids $!"
	sleep 5   # games that start at the same moment sometimes hang in the main menu
	if [ $(echo $pids | wc -w) -eq 4 ]; then
		for pid in $pids; do wait "$pid" || failed=1; done
		pids=
	fi
done
for pid in $pids; do wait "$pid" || failed=1; done
exit $failed
