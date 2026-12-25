#! /vendor/bin/sh

# Copyright (c) 2009-2016, The Linux Foundation. All rights reserved.
#
# Redistribution and use in source and binary forms, with or without
# modification, are permitted provided that the following conditions are met:
#     * Redistributions of source code must retain the above copyright
#       notice, this list of conditions and the following disclaimer.
#     * Redistributions in binary form must reproduce the above copyright
#       notice, this list of conditions and the following disclaimer in the
#       documentation and/or other materials provided with the distribution.
#     * Neither the name of The Linux Foundation nor
#       the names of its contributors may be used to endorse or promote
#       products derived from this software without specific prior written
#       permission.
#
# THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
# AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
# IMPLIED WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
# NON-INFRINGEMENT ARE DISCLAIMED.  IN NO EVENT SHALL THE COPYRIGHT OWNER OR
# CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
# EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
# PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS;
# OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
# WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR
# OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF
# ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
#

# Keep cached profiles when firmware is temporarily unavailable.
cache=/data/vendor/modem_config
source_dir=/vendor/firmware_mnt/image/modem_pr
version=/vendor/firmware_mnt/verinfo/ver_info.txt

stage="$cache/.incoming"
backup="$cache/.previous"

discard_tree() {
    [ -d "$1" ] || return 0
    chmod -R g+w "$1" && rm -rf "$1"
}

# Before publication, any entries not yet moved still belong to the old
# version. After publication starts, move new entries aside before restoring.
recover_profiles() {
    [ -d "$backup" ] || return 0
    if [ -d "$backup/.publishing" ]; then
        for entry in "$cache"/*; do
            [ -e "$entry" ] || continue
            mv "$entry" "$stage/" || return 1
        done
        rmdir "$backup/.publishing" || return 1
    fi
    for entry in "$backup"/*; do
        [ -e "$entry" ] || continue
        mv "$entry" "$cache/" || return 1
    done
    rmdir "$backup"
}

refresh_profiles() {
    recover_profiles || return 1
    discard_tree "$stage" || return 1
    [ -s "$version" ] || return 1
    current=$(cat "$version") || return 1
    [ -n "$current" ] || return 1
    if [ -s "$cache/ver_info.txt" ] && [ -f "$cache/mbn_ota.txt" ] &&
            [ "$current" = "$(cat "$cache/ver_info.txt")" ]; then
        return 0
    fi

    set -- "$source_dir"/mcfg/configs/*
    [ -e "$1" ] && [ -r "$source_dir/mbn_ota.txt" ] || return 1

    # Stage before replacing profiles. A full /data or failed firmware
    # read must not remove the working copy. Hidden staging is excluded by *.
    mkdir -m 0700 "$stage" || return 1
    cp --preserve=m -dr "$@" "$stage/" || return 1
    cp --preserve=m -d "$source_dir/mbn_ota.txt" "$version" "$stage/" || return 1
    chown -hR radio.root "$stage"/* || return 1

    mkdir -m 0700 "$backup" || return 1
    for entry in "$cache"/*; do
        [ -e "$entry" ] || continue
        mv "$entry" "$backup/" || return 1
    done
    mkdir "$backup/.publishing" || return 1
    for entry in "$stage"/*; do
        [ "$entry" = "$stage/ver_info.txt" ] && continue
        mv "$entry" "$cache/" || return 1
    done
    mv "$stage/ver_info.txt" "$cache/" || return 1
    # Renaming the backup commits the replacement. Never restore from
    # a partially deleted backup after an interrupted cleanup.
    mv "$backup" "$cache/.retired" || return 1
    discard_tree "$cache/.retired"
    rmdir "$stage"
}

# QCRIL waits for this end-of-attempt signal even on a cache hit.
if ! discard_tree "$cache/.retired" || ! refresh_profiles; then
    echo "redwood: modem profile refresh incomplete" >&2
    recover_profiles || echo "redwood: modem profile recovery pending" >&2
fi
chmod g-w "$cache"
setprop ro.vendor.ril.mbn_copy_completed 1
