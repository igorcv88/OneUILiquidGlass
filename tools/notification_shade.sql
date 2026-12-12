-- One row per NotificationShade layer. Run once per Perfetto capture.
-- Use TX and buffer layers separately. Durations measure frame lifetime,
-- not frame interval or CPU time. Deadline flags overlap.
WITH frames AS (
  SELECT layer_name, dur / 1e6 AS ms, present_type, jank_type,
         surface_frame_token AS token
  FROM actual_frame_timeline_slice
  WHERE dur > 0 AND layer_name LIKE '%NotificationShade%'
)
SELECT layer_name,
       COUNT(*) AS slices,
       COUNT(DISTINCT token) AS distinct_tokens,
       SUM(present_type = 'Late Present') AS late,
       SUM(present_type IN ('Late Present','On-time Present','Early Present')) AS classified,
       SUM(jank_type LIKE '%App Deadline Missed%') AS app_miss,
       SUM(jank_type LIKE '%SurfaceFlinger GPU Deadline Missed%') AS sf_gpu_miss,
       SUM(jank_type LIKE '%Buffer Stuffing%') AS buffer_stuffing,
       ROUND(PERCENTILE(ms, 50), 2) AS lifetime_p50_ms,
       ROUND(PERCENTILE(ms, 95), 2) AS lifetime_p95_ms
FROM frames GROUP BY layer_name ORDER BY slices DESC;
