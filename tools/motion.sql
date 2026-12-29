-- SPDX-License-Identifier: Apache-2.0
-- Run in Perfetto's SQL query tab. Group multiple layers of the same app
-- frame together. SurfaceFlinger display frames use a separate token.
WITH frames AS (
    SELECT upid,
           CASE WHEN surface_frame_token > 0 THEN 'app' ELSE 'display' END AS kind,
           CASE WHEN surface_frame_token > 0 THEN surface_frame_token
                ELSE display_frame_token END AS token,
           MAX(ts + dur) - MIN(ts) AS span_ns,
           MAX(CASE WHEN present_type = 'Dropped Frame'
                          OR jank_type LIKE '%Dropped Frame%' THEN 1
                    WHEN present_type IS NULL OR present_type IN
                        ('Unknown Present', 'Unspecified Present') THEN NULL
                    ELSE 0 END) AS dropped,
           MAX(CASE WHEN present_type = 'Late Present' THEN 1
                    WHEN present_type IS NULL OR present_type IN
                        ('Unknown Present', 'Unspecified Present') THEN NULL
                    ELSE 0 END) AS late,
           MAX(CASE WHEN jank_type IS NULL OR jank_type = 'Unspecified' THEN NULL
                    WHEN jank_type = 'None' THEN 0 ELSE 1 END) AS flagged
    FROM actual_frame_timeline_slice
    WHERE dur > 0 AND (surface_frame_token > 0 OR display_frame_token > 0)
    GROUP BY upid, kind, token
)
SELECT COALESCE(process.name, 'unknown') AS process_name,
       frames.upid, kind, COUNT(*) AS frames_seen,
       SUM(dropped) AS dropped_frames, SUM(late) AS late_frames,
       COUNT(flagged) AS classified, SUM(flagged) AS janky_frames,
       ROUND(100.0 * AVG(flagged), 2) AS jank_pct,
       ROUND(PERCENTILE(span_ns, 95) / 1000000.0, 2) AS p95_span_ms
FROM frames LEFT JOIN process USING (upid)
GROUP BY frames.upid, kind, process.name
ORDER BY frames_seen DESC;
