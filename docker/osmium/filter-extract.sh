#!/usr/bin/env bash
# Usage: filter-extract EXTRACT RUN_DIR
set -euo pipefail
export LC_ALL=C
extract=$1
run=$2
index=$(mktemp -d)
trap 'rm -rf "$index"' EXIT

# grep exits 1 when nothing matches. That is an answer, not an error; 2 and above are errors.
keep() { grep -F -f "$1" || [ $? -eq 1 ]; }

osmium fileinfo -g header.option.osmosis_replication_timestamp "$extract" > "$run/snapshot.txt"
osmium export --no-progress -f geojsonseq -x print_record_separator=false \
    -a type,id,version,timestamp -i "sparse_file_array,$index/nodes" "$extract" \
    | keep "$run/feature-patterns.txt" > "$run/features.geojsonl"
osmium cat --no-progress -t relation -f opl "$extract" \
    | keep "$run/relation-patterns.txt" > "$run/relations.opl"
