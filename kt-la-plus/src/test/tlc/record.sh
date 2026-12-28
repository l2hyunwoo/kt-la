#!/bin/sh
# record.sh <tla2tools.jar> [tla2tools-1.7.4.jar]: runs TLC on the specs of the tests and keeps its output for tests without TLC
set -e
cd "$(dirname "$0")"
run() { # jar, spec, config, name, format of -dump, another option
    java -Dfile.encoding=UTF-8 -cp "$1" tlc2.TLC -deadlock $6 -workers 1 -metadir "$tmp" -dump "$5" "$tmp/graph" -config "$3.cfg" "$2.tla" > "$tmp/log" || true
    mv "$tmp/graph.dot" "recorded/$4.dot"
    # Leave out the lines with folders and the name of this computer.
    grep -vE '^(Parsing file|Running |Starting)' "$tmp/log" > "recorded/$4.log"
}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp" ./*_TTrace_*' EXIT
for config in Queue QueueSymmetry QueueView QueueStopped; do run "$1" Queue $config $config dot,actionlabels; done
for config in Small SmallTwo SmallJump SmallNear SmallAlias; do run "$1" Small $config $config dot,actionlabels; done
run "$1" Values Values Values dot,actionlabels
run "$1" Queue QueueStopped QueueContinued dot,actionlabels -continue
run "$1" Queue QueueStopped QueueTool dot,actionlabels "-continue -tool"
run "$1" Argument Argument Argument dot,actionlabels
run "$1" Small Small SmallNoLabels dot
run "$1" Queue Queue QueueStrict dot,actionlabels,strict
run "$1" Small SmallNear SmallNearConstrained dot,actionlabels,constrained
if [ -n "$2" ]; then run "$2" Queue Queue QueueOldTlc dot,actionlabels; fi
