#!/data/data/com.termux/files/usr/bin/sh
# OneUILiquidGlass — Shade contrast (PR240): final physical validation (one build, three stages).
#
# Termux, root (su). Manual: Enter starts each stage, 'p' + Enter skips it. Inside a stage: Enter
# BEFORE EACH OPENING of the shade (writes an opening marker, so every generation is attributed to one
# opening of one stage), 'c' + Enter takes one screenshot (at most 2 per stage), 'f' + Enter ends the
# stage. Same three contrast stages as R2: HOME (launcher), SOUND (SoundCloud with the player), GOV
# (gov.br, mixed light/dark backdrop). An optional fourth, EXTREME, opens a local page that alternates
# black and white every 4 s under the open shade (the extreme-change test; not required).
#
# R2 method (validated): no background logcat (it failed in R1), no 'logcat -c', no compositor or
# SystemUI restart, no optical property changed. Each stage writes a BEGIN and an END marker to the
# log buffer; after END the buffer is dumped ONCE ('logcat -d') and the lines between the two markers
# are kept (OULG tags only). Both markers and the dump's exit code are checked and recorded. Java
# trace (debug.oulg.trace) is set to 1 during the stages and restored on any exit; the native trace is
# not touched. Clocks: OULG 't=' is elapsedRealtime (ms), 'captured='/'up=' are uptime (ms), logcat's
# own column is wall time: compare like with like.
#
# Output: /storage/emulated/0/Download/OULG_SHADE_CONTRAST_FINAL_<ts>.tar.gz (kept under ~30 MB). The
# screenshots can show personal content: keep the archive private, never attach it to a PR.
#
# Usage: sh collect-shade-contrast-final.sh

set -u

TS="$(date +%Y%m%d_%H%M%S)"
NAME="OULG_SHADE_CONTRAST_FINAL_${TS}"
BASE="/storage/emulated/0/Download"
OUT="${BASE}/${NAME}"
ARCHIVE="${BASE}/${NAME}.tar.gz"
LIMIT_BYTES=$((29 * 1024 * 1024))
SNAP_MAX=2
PKG="io.github.igorcv88.oneuiliquidglass"
mkdir -p "$OUT" || { echo "cannot write $OUT"; exit 1; }

root() { su -c "$*"; }

# ---------------------------------------------------------------- trace property (snapshot + restore)
ORIG_TRACE="$(getprop debug.oulg.trace)"
echo "debug.oulg.trace=${ORIG_TRACE}" > "$OUT/props-orig.txt"
RESTORED=0
restore() {
    [ "$RESTORED" = 1 ] && return
    RESTORED=1
    root "setprop debug.oulg.trace '${ORIG_TRACE}'" 2>/dev/null
    echo "[restore] debug.oulg.trace='${ORIG_TRACE}' (now '$(getprop debug.oulg.trace)')"
}
trap 'restore; exit 130' INT TERM
trap restore EXIT

uptime_s() { cut -d ' ' -f 1 /proc/uptime; }
pid_start() { root "cut -d ' ' -f 22 /proc/$1/stat" 2>/dev/null; }

identity() {
    {
        echo "=== $(date -Iseconds) boottime=$(uptime_s)"
        apk="$(root "pm path $PKG" 2>/dev/null | head -n 1 | sed 's/^package://')"
        echo "apk_sha256=$(root "sha256sum '$apk'" 2>/dev/null | cut -d ' ' -f 1)"
        root "dumpsys package $PKG" 2>/dev/null | grep -m 2 -E "versionCode|versionName" | sed 's/^ *//'
        echo "sf_build=$(root 'cat /data/misc/surfaceflinger/oulg_build' 2>/dev/null)"
        echo "sf_health=$(root 'cat /data/misc/surfaceflinger/oulg_health' 2>/dev/null | tr '\n' ' ')"
        sf="$(root 'pidof surfaceflinger')"; ui="$(root 'pidof com.android.systemui')"
        echo "sf_pid=$sf sf_start=$(pid_start "$sf")"
        echo "sysui_pid=$ui sysui_start=$(pid_start "$ui")"
        for p in debug.oulg.sf.optics debug.oulg.sf.clear debug.oulg.trace debug.oulg.shadeinkonly \
                 debug.oulg.shadeexcept debug.oulg.shadeinkprefer debug.oulg.shadelightadapt debug.oulg.shadesample \
                 debug.oulg.shaderefract debug.oulg.sf.srstruct; do
            echo "$p=$(getprop "$p")"
        done
        echo "density=$(wm density 2>/dev/null | tr '\n' ' ') size=$(wm size 2>/dev/null | tr '\n' ' ')"
    } > "$1"
}

open_mark() {
    # $1 stage, $2 opening number: written before the user pulls the shade.
    u="$(uptime_s)"
    echo "OPEN $1 #$2 boottime=$u wall=$(date -Iseconds)" >> "$OUT/marks.txt"
    root "log -t OULG_MARK 'OULG_OPEN $1 #$2 $TS boottime=$u'" 2>/dev/null
}

mark() {
    # $1 BEGIN|END, $2 stage. The marker goes to the same buffer the dump reads.
    u="$(uptime_s)"
    echo "$1 $2 boottime=$u wall=$(date -Iseconds)" >> "$OUT/marks.txt"
    root "log -t OULG_MARK 'OULG_FINAL_$1 $2 $TS boottime=$u'" 2>/dev/null
}

extract() {
    # $1 stage: one dump of the buffer, the lines between this stage's markers, OULG tags only.
    d="$OUT/$1"
    root "logcat -d -v threadtime -b main,system" > "$d/buffer.tmp" 2>/dev/null
    rc=$?
    awk -v b="OULG_FINAL_BEGIN $1 $TS" -v e="OULG_FINAL_END $1 $TS" '
        index($0, b) { on = 1; begin = 1 }
        on && ($0 ~ / OULG/ ) { print }
        index($0, e) { on = 0; end = 1 }
        END { print "markers begin=" (begin ? 1 : 0) " end=" (end ? 1 : 0) > "/dev/stderr" }
    ' "$d/buffer.tmp" > "$d/oulg.txt" 2> "$d/markers.txt"
    rm -f "$d/buffer.tmp"
    echo "dump_rc=$rc" >> "$d/markers.txt"
    echo "lines=$(wc -l < "$d/oulg.txt")" >> "$d/markers.txt"
    grep -q "begin=1 end=1" "$d/markers.txt" || echo "WARN: markers incomplete for $1 (buffer rolled over?)" | tee -a "$d/markers.txt"
}

summary() {
    # $1 stage: per generation, compact facts from the stage's own lines (no notification text):
    # the opening marker it belongs to, the APPLIED ink of each decision (candidate= is what the
    # policy would pick from that sample, not what is drawn), plan reason, evidence population, the
    # projection error per row once the stack was still, the cross-opening memory (match reason at
    # the decision, ink endorsed by resting evidence, ink stored at close) and the correction reasons.
    f="$OUT/$1/oulg.txt"
    {
        echo "== $1"
        awk '
            function gen() { match($0, /generation=[0-9]+/); return substr($0, RSTART + 11, RLENGTH - 11) }
            function val(k,   r) { if (match($0, " " k "=[^ ]+")) { r = substr($0, RSTART + length(k) + 2, RLENGTH - length(k) - 2); return r } return "-" }
            /OULG_OPEN / { match($0, /OULG_OPEN [A-Z]+ #[0-9]+/); opening = substr($0, RSTART + 10, RLENGTH - 10) }
            /event=SHADE_OPEN_BEGIN/ { g = gen(); if (!(g in gens)) order[++ng] = g; gens[g] = 1; at[g] = opening }
            /event=SHADE_INK_DECISION/ {
                g = gen(); dec[g]++
                if (match($0, /evidence=\[.*\] memory=/)) ev[g] = substr($0, RSTART + 10, RLENGTH - 19)
                if (match($0, /memory=\[.*\] endorsed=/)) mem[g] = substr($0, RSTART + 8, RLENGTH - 19)
                if (!(g in first)) first[g] = val("applied")
                seq[g] = seq[g] " " val("applied") "@" val("tFromOpen") "ms(" val("cause") ",plan=" val("plan") ",early=" val("earlyDraws") ")"
                if (val("cause") !~ /^opening/) rev[g]++
            }
            /event=SHADE_INK_SAMPLE/ {
                g = gen(); smp[g]++
                if (/revision:pending/) pend[g]++
                last[g] = "applied=" val("applied") " candidate=" val("candidate") " note=" val("note") " revisions=" val("revisions") " exceptions=" val("exceptions")
                n = split($0, parts, /\//)
                for (i = 1; i <= n; i++) if (parts[i] ~ /^(unreachable|legible|gain|noDarken|noSample|notMeasured|disagree|waitingSecond|transport|revisionPending|unreliable|imperceptible|committed:[a-zA-Z]+)/) { sub(/[];].*$/, "", parts[i]); why[g, parts[i]]++; whys[g] = 1 }
            }
            /event=SHADE_INK_SAMPLE/ { endo[gen()] = val("endorsed") }
            /event=SHADE_INK_MEMORY/ { g = gen(); stored[g] = val("stored") "/units=" val("units") "/" val("lattice") }
            /event=SHADE_STACK_PROJECTION/ { g = gen(); proj[g] = val("worstDy") }
            /event=SHADE_INK_CORRECTION/ && !/ to=1\.000/ { corr[gen()]++ }
            END {
                p = ""; flips = 0; prev = ""
                for (j = 1; j <= ng; j++) {
                    f1 = (order[j] in first) ? first[order[j]] : "-"
                    p = p " " f1
                    if (prev != "" && f1 != "-" && f1 != prev) flips++
                    if (f1 != "-") prev = f1
                }
                printf "first-decision ink per opening:%s  (changes between successive openings: %d)\n", p, flips
                for (j = 1; j <= ng; j++) {
                    g = order[j]
                    r = ""
                    for (k in why) { split(k, kk, SUBSEP); if (kk[1] == g) r = r " " kk[2] "=" why[k] }
                    printf "gen=%s opening=%s decisions=%d revisions=%d samples=%d pendingSamples=%d correctionsEntered=%d projWorstDy=%s\n  seq=%s\n  evidence=%s\n  memory=%s endorsed=%s stored=%s\n  last: %s\n  reasons:%s\n",
                        g, at[g] == "" ? "?" : at[g], dec[g], rev[g], smp[g], pend[g], corr[g], (g in proj) ? proj[g] : "-", seq[g], ev[g],
                        (g in mem) ? mem[g] : "-", (g in endo) ? endo[g] : "-", (g in stored) ? stored[g] : "-", last[g], r
                }
            }' "$f"
        echo "panelDim!=0: $(grep -c 'panelDim=0\.[0-9]*[1-9]' "$f")"
        echo "MEDIA_INK changes: $(grep -c 'event=MEDIA_INK' "$f")"
    } >> "$OUT/summary.txt"
}

ask() {
    echo ""
    echo "================================================================"
    echo "STAGE $1"
    echo "$2"
    printf "[Enter] start  |  p + [Enter] skip > "
    read -r a
    case "$a" in p|P) echo "SKIPPED $1" >> "$OUT/stages.txt"; return 1 ;; esac
    return 0
}

stage() {
    # $1 id, $2 instruction.
    ask "$1" "$2" || return 0
    mkdir -p "$OUT/$1"
    identity "$OUT/$1/identity-begin.txt"
    mark BEGIN "$1"
    n=0; o=0
    echo "  Before EACH opening of the shade press [Enter] (opening marker). 'c' + [Enter] screenshot, 'f' + [Enter] end."
    while :; do
        printf "  %s: openings marked %d | [Enter] next opening, c screenshot (%d/%d), f end > " "$1" "$o" "$n" "$SNAP_MAX"
        read -r a
        case "$a" in
            c|C)
                if [ "$n" -ge "$SNAP_MAX" ]; then echo "  screenshot limit reached"; continue; fi
                n=$((n + 1))
                echo "screenshot $n boottime=$(uptime_s) wall=$(date -Iseconds)" >> "$OUT/$1/screens.txt"
                root "screencap -p '$OUT/$1/screen-$n.png'" 2>/dev/null
                echo "  screenshot $n saved" ;;
            f|F) break ;;
            *)
                o=$((o + 1))
                open_mark "$1" "$o"
                echo "  opening #$o marked: pull the shade now, hold ~3 s, close." ;;
        esac
    done
    mark END "$1"
    sleep 1
    identity "$OUT/$1/identity-end.txt"
    extract "$1"
    summary "$1"
    echo "DONE $1" >> "$OUT/stages.txt"
}

# ---------------------------------------------------------------- preflight
echo "OneUILiquidGlass Shade contrast final collector -> $OUT"
root "id" 2>/dev/null | grep -q "uid=0" || { echo "root (su) required"; exit 1; }
identity "$OUT/identity-before.txt"
cat "$OUT/identity-before.txt"
case "$(getprop debug.oulg.sf.clear)" in *tm:2*) echo "OK tm:2 present (an exceptional lift can be carried)";;
    *) echo "NOTE no tm:2: every correction stays identity (expected fallback: foreground only)";; esac
root "setprop debug.oulg.trace 1"
echo "debug.oulg.trace=1 for the stages (restored on exit)."

cat <<'EOF'

Protocol, for each stage: with the app already in front, press [Enter], open the shade, keep it still
about 3 s, close it; three openings per stage ([Enter] before each one). Then 'f' + [Enter]. Do not
switch apps while the shade is moving. Take a screenshot ('c') of anything wrong (wrong ink, a dark
veil/penumbra in the middle of the cards, a flip after opening, the player's title/controls changing
colour). Expected (references, not rules per app):
  HOME  : white text from the first appearance; native glass; no correction.
  SOUND : white text from the first appearance on every opening; no penumbra; the player unchanged.
          On the last opening expand a group.
  GOV   : black text from the first appearance (no flip), light cards untouched; a dark area may stay
          below 3:1 where no subtle lift reaches (logged as "unreachable"). Scroll the stack once.
  REPEAT: the same paused mid-tone scene (e.g. a paused video frame) opened six times without
          touching the app: the same ink on every opening ("changes between successive openings: 0").
EOF

stage HOME "Launcher (home screen with the reference wallpaper)."
stage SOUND "SoundCloud in front with the player (last opening: expand a group)."
stage GOV "gov.br in front (last opening: scroll the notification stack)."
stage REPEAT "A paused mid-tone scene in front (pause a video on a mid-grey frame). Open the shade SIX times; do not touch the app in between."

HTML="$BASE/oulg_extreme.html"
cat > "$HTML" <<'EOF'
<!doctype html><html><head><meta name="viewport" content="width=device-width"><title>OULG extreme</title></head>
<body style="margin:0;height:100vh;background:#000" onload="var b=0;setInterval(function(){b=!b;document.body.style.background=b?'#fff':'#000'},4000)"></body></html>
EOF
stage EXTREME "Optional (p to skip). Open Download/oulg_extreme.html in the browser (black/white every 4 s). Open the shade ONCE and keep it open ~12 s (three swaps), then close."
rm -f "$HTML"

# ---------------------------------------------------------------- package
identity "$OUT/identity-after.txt"
for f in "$OUT/identity-before.txt" "$OUT/identity-after.txt"; do grep -E "pid=|apk_sha256" "$f"; done > "$OUT/provenance-check.txt"
cat "$OUT/summary.txt" 2>/dev/null
tar -czf "$ARCHIVE" -C "$BASE" "$NAME" 2>/dev/null
size="$(wc -c < "$ARCHIVE" 2>/dev/null || echo 0)"
if [ "$size" -gt "$LIMIT_BYTES" ]; then
    echo "archive ${size} bytes > limit: dropping screenshots beyond the first per stage"
    find "$OUT" -name 'screen-2.png' -delete
    tar -czf "$ARCHIVE" -C "$BASE" "$NAME" 2>/dev/null
fi
echo ""
echo "Saved: $ARCHIVE ($(wc -c < "$ARCHIVE") bytes). Folder kept: $OUT"
echo "Press Enter to finish (trace is restored on exit)."
read -r _
