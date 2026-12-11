#!/data/data/com.termux/files/usr/bin/sh
# OneUILiquidGlass PR #239 — Consolidated Physical Validation Collector (Optics 30)
#
# Manual Termux-controlled stages (Enter to start/stop, 's' + Enter to skip).
# Separates instrumented diagnostic stages (trace=1) from clean benchmark stages (trace=0).
# Restores all debug properties on exit (normal or Ctrl-C) and writes archive to /sdcard/Download/.
# Never uses screenrecord as primary optical evidence (uses lossless screencap -p + dumpsys SurfaceFlinger).

set -u

TS="$(date +%Y%m%d_%H%M%S)"
OUT="/sdcard/Download/OULG_PR239_CONSOLIDATED_${TS}"
mkdir -p "$OUT"

# Snapshot initial properties for guaranteed restoration on exit.
ORIG_TRACE="$(getprop debug.oulg.trace 2>/dev/null || true)"
ORIG_SF_DEBUG="$(getprop debug.oulg.sf.debug 2>/dev/null || true)"
ORIG_QSDEOPT="$(getprop debug.oulg.qsdeopt 2>/dev/null || true)"
ORIG_QSPOPUP="$(getprop debug.oulg.qspopupcoherent 2>/dev/null || true)"
ORIG_DEFER="$(getprop debug.oulg.previewqsdefer 2>/dev/null || true)"

restore_props() {
    su -c "setprop debug.oulg.trace '${ORIG_TRACE}'" 2>/dev/null || true
    su -c "setprop debug.oulg.sf.debug '${ORIG_SF_DEBUG}'" 2>/dev/null || true
    su -c "setprop debug.oulg.qsdeopt '${ORIG_QSDEOPT}'" 2>/dev/null || true
    su -c "setprop debug.oulg.qspopupcoherent '${ORIG_QSPOPUP}'" 2>/dev/null || true
    su -c "setprop debug.oulg.previewqsdefer '${ORIG_DEFER}'" 2>/dev/null || true
    echo "[restore] Properties restored."
}
trap restore_props EXIT INT TERM

log_identity() {
    local file="$1"
    {
        echo "=== TIMESTAMP $(date -Iseconds) ==="
        echo "apk=$(su -c 'dumpsys package io.github.igorcv88.oneuiliquidglass | grep -E "versionCode|versionName"' 2>/dev/null)"
        echo "sf.optics=$(getprop debug.oulg.sf.optics)"
        echo "sf.clear=$(getprop debug.oulg.sf.clear)"
        echo "sf.debug=$(getprop debug.oulg.sf.debug)"
        echo "trace=$(getprop debug.oulg.trace)"
        echo "qsdeopt=$(getprop debug.oulg.qsdeopt)"
        echo "sf_pid=$(su -c 'pidof surfaceflinger' 2>/dev/null)"
        echo "sysui_pid=$(su -c 'pidof com.android.systemui' 2>/dev/null)"
        echo "sf_build=$(su -c 'cat /data/misc/surfaceflinger/oulg_build 2>/dev/null' || true)"
        echo "sf_health=$(su -c 'cat /data/misc/surfaceflinger/oulg_health 2>/dev/null' || true)"
        echo "sf_struct=$(su -c 'cat /data/misc/surfaceflinger/oulg_struct 2>/dev/null' || true)"
        echo "thermal=$(su -c 'dumpsys thermalservice | grep -E "Current Status|SKIN" | head -n 6' 2>/dev/null)"
    } > "$file"
}

take_snapshot() {
    local dir="$1"
    mkdir -p "$dir"
    su -c "screencap -p '${dir}/screen.png'" 2>/dev/null || true
    su -c "dumpsys SurfaceFlinger --list" > "${dir}/sf-list.txt" 2>/dev/null || true
    su -c "dumpsys SurfaceFlinger" > "${dir}/sf.txt" 2>/dev/null || true
    grep -E "BlurRegion|blurRadius|cornerRadius|VRI-NotificationShade" "${dir}/sf.txt" > "${dir}/blur-regions.txt" 2>/dev/null || true
}

prompt_stage() {
    local id="$1"
    local desc="$2"
    echo ""
    echo "============================================================"
    echo "STAGE ${id}: ${desc}"
    echo "Press [Enter] to START, or type 's' + [Enter] to SKIP:"
    read -r ans
    if [ "$ans" = "s" ] || [ "$ans" = "S" ]; then
        echo "SKIPPED ${id}" >> "${OUT}/stages.txt"
        return 1
    fi
    return 0
}

wait_stop() {
    local id="$1"
    echo ">>> Performing ${id}... Press [Enter] when DONE (type 'c' + [Enter] for lossless snapshot):"
    local idx=1
    while read -r line; do
        if [ "$line" = "c" ] || [ "$line" = "C" ]; then
            local sdir="${OUT}/${id}/snap-$(printf '%02d' "$idx")"
            echo "  [snap #${idx}] Capturing lossless screencap + SF dump..."
            take_snapshot "$sdir"
            idx=$((idx + 1))
            echo "  [snap #${idx}] Saved. Press 'c' for another snapshot or [Enter] to finish stage."
        else
            break
        fi
    done
}

echo "OneUILiquidGlass PR #239 Consolidated Collector -> ${OUT}"
log_identity "${OUT}/identity-before.txt"
cat "${OUT}/identity-before.txt"

# =====================================================================
# PART A: INSTRUMENTED DIAGNOSTIC STAGES (debug.oulg.trace=1)
# =====================================================================
su -c "setprop debug.oulg.trace 1"
su -c "logcat -c"

if prompt_stage "DIAG_WP1_POPUP" "QS Popup Wi-Fi/BT/Brightness/Volume (5 open/close cycles: verify QsRimControl ready=true, path=draw, 0 recomposes, no double outline, no 0-radius flash)"; then
    mkdir -p "${OUT}/DIAG_WP1_POPUP"
    su -c "logcat -v threadtime -s OULG:I OULG_SF:I" > "${OUT}/DIAG_WP1_POPUP/logcat.txt" &
    LPID=$!
    wait_stop "DIAG_WP1_POPUP"
    kill "$LPID" 2>/dev/null || true
    echo "DONE DIAG_WP1_POPUP" >> "${OUT}/stages.txt"
fi

if prompt_stage "DIAG_WP2_GRID" "QS Grid Expansion (slowly expand past 1560/2278, reverse, expand to end; press 'c' at normal & bright states for lossless snapshots; captures SF_XFADE k= and SF_COMPILE_COST / SF_PROGBIN)"; then
    mkdir -p "${OUT}/DIAG_WP2_GRID"
    su -c "logcat -v threadtime -s OULG:I OULG_SF:I" > "${OUT}/DIAG_WP2_GRID/logcat.txt" &
    LPID=$!
    wait_stop "DIAG_WP2_GRID"
    kill "$LPID" 2>/dev/null || true
    echo "DONE DIAG_WP2_GRID" >> "${OUT}/stages.txt"
fi

if prompt_stage "DIAG_WP3_SHADE" "Notification Shade (light, dark, bimodal backdrops + scroll + lateral QS<->Shade 3x: verify stack-resting region, SHADE_REGIONAL_TONE path=compositor, 0 TextPlate, atomic QS<->Shade struct tag 46.25<->44.25)"; then
    mkdir -p "${OUT}/DIAG_WP3_SHADE"
    su -c "logcat -v threadtime -s OULG:I OULG_SF:I" > "${OUT}/DIAG_WP3_SHADE/logcat.txt" &
    LPID=$!
    wait_stop "DIAG_WP3_SHADE"
    kill "$LPID" 2>/dev/null || true
    echo "DONE DIAG_WP3_SHADE" >> "${OUT}/stages.txt"
fi

if prompt_stage "DIAG_WP4_CAPTURE" "CaptureHub per-class stats (open/close Shade 5x + QS 5x + wait 15s: verify CAPTURE_STATS class=A/P/L, observedHz <= 8 for P, R5g previewAgeMs <= 250)"; then
    mkdir -p "${OUT}/DIAG_WP4_CAPTURE"
    su -c "logcat -v threadtime -s OULG:I OULG_SF:I" > "${OUT}/DIAG_WP4_CAPTURE/logcat.txt" &
    LPID=$!
    wait_stop "DIAG_WP4_CAPTURE"
    kill "$LPID" 2>/dev/null || true
    echo "DONE DIAG_WP4_CAPTURE" >> "${OUT}/stages.txt"
fi

# =====================================================================
# PART B: CLEAN BENCHMARK STAGES (debug.oulg.trace=0, no screenrecord)
# =====================================================================
su -c "setprop debug.oulg.trace 0"

if prompt_stage "BENCH_IDLE" "Clean IDLE CPU attribution (20s screen on, untouched; check Thermal Status <= 1)"; then
    mkdir -p "${OUT}/BENCH_IDLE"
    log_identity "${OUT}/BENCH_IDLE/thermal-start.txt"
    su -c "top -H -b -n 4 -d 5 -p \$(pidof com.android.systemui)" > "${OUT}/BENCH_IDLE/sysui-threads.txt" 2>/dev/null || true
    log_identity "${OUT}/BENCH_IDLE/thermal-end.txt"
    echo "DONE BENCH_IDLE" >> "${OUT}/stages.txt"
fi

if prompt_stage "BENCH_QS" "Clean QS + Popup Framestats (5 cycles QS + Wi-Fi/BT popup, trace=0)"; then
    mkdir -p "${OUT}/BENCH_QS"
    log_identity "${OUT}/BENCH_QS/thermal-start.txt"
    su -c "dumpsys gfxinfo com.android.systemui reset" >/dev/null 2>&1 || true
    wait_stop "BENCH_QS"
    su -c "dumpsys gfxinfo com.android.systemui framestats" > "${OUT}/BENCH_QS/framestats.txt" 2>/dev/null || true
    log_identity "${OUT}/BENCH_QS/thermal-end.txt"
    echo "DONE BENCH_QS" >> "${OUT}/stages.txt"
fi

if prompt_stage "BENCH_SHADE" "Clean Shade Framestats (5 cycles Shade open/scroll/close, trace=0)"; then
    mkdir -p "${OUT}/BENCH_SHADE"
    log_identity "${OUT}/BENCH_SHADE/thermal-start.txt"
    su -c "dumpsys gfxinfo com.android.systemui reset" >/dev/null 2>&1 || true
    wait_stop "BENCH_SHADE"
    su -c "dumpsys gfxinfo com.android.systemui framestats" > "${OUT}/BENCH_SHADE/framestats.txt" 2>/dev/null || true
    log_identity "${OUT}/BENCH_SHADE/thermal-end.txt"
    echo "DONE BENCH_SHADE" >> "${OUT}/stages.txt"
fi

log_identity "${OUT}/identity-final.txt"
ARCHIVE="/sdcard/Download/OULG_PR239_CONSOLIDATED_${TS}.tar.gz"
tar -czf "$ARCHIVE" -C "$OUT" .
echo ""
echo "Collection complete: ${ARCHIVE}"
