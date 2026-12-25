#!/bin/bash
#
# Copyright (C) 2024 The LineageOS Project
#           (C) 2026 Paranoid Android
#
# SPDX-License-Identifier: Apache-2.0
#

set -eo pipefail
export LC_ALL=C

if [[ $# -le 2 ]]; then
    echo "syntax: generate_db.sh sqlite3 target_db sql_file0 sql_file1..."
    exit 1
fi

SQLITE=$1
if [[ ! -x "$SQLITE" ]]; then
    echo "sqlite binary not found or not executable: $SQLITE"
    exit 1
fi

TARGET_DB=$2

shift 2

# Split the config sql and ecc sql files
for file in "$@"; do
    if [[ ! -s "$file" || ! -r "$file" ]]; then
        echo "Missing or unreadable radio migration: $file" >&2
        exit 1
    fi
    if [[ $file == *_config.sql ]]; then
        CONFIG_SQL_FILES+=("$file")
    else
        ECC_SQL_FILES+=("$file")
    fi
done

# Sort the files by the version in their name, as they come from both the
# device and vendor trees
sort_by_version() {
    for file in "$@"; do
        printf '%s\t%s\n' "$(basename "$file")" "$file"
    done | sort -V -k1,1 | cut -f2
}

if (( ! ${#CONFIG_SQL_FILES[@]} || ! ${#ECC_SQL_FILES[@]} )); then
    echo "Radio database needs both ECC and configuration migrations" >&2
    exit 1
fi
config=$(sort_by_version "${CONFIG_SQL_FILES[@]}")
ecc=$(sort_by_version "${ECC_SQL_FILES[@]}")
mapfile -t CONFIG_SQL_FILES <<< "$config"
mapfile -t ECC_SQL_FILES <<< "$ecc"

# Config migrations should be applied after ecc migrations
ORDERED_MIGRATIONS=("${ECC_SQL_FILES[@]}" "${CONFIG_SQL_FILES[@]}")

# The migrations use double-quoted string literals, which sqlite3 only
# accepts when built with SQLITE_DQS, so convert them to single quotes.
tmp="$TARGET_DB.partial"
trap 'rm -f "$tmp" "$tmp-journal"' EXIT
rm -f "$tmp" "$tmp-journal"
{
    echo ".bail on"
    echo "BEGIN TRANSACTION;"
    for file in "${ORDERED_MIGRATIONS[@]}"; do
        sed "s/\"/'/g" "$file"
        echo
    done
    echo "COMMIT TRANSACTION;"
} | "$SQLITE" "$tmp"
mv -f "$tmp" "$TARGET_DB"
