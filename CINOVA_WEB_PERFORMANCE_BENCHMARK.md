# CINOVA Web UI Performance Benchmark

All values below are actual measurements from `WebPerformanceBenchmarkTest` (`MockWebServer` with 350 ms simulated origin latency, simulated multi-row `MainAPI` with 20 ms fast row + 600 ms slow row, and simulated multi-link extractor with 25 ms fast link + 550 ms slow link).

| Metric | Before | After | Improvement |
| --- | --- | --- | --- |
| Home first content | 660 ms | 25 ms | 96.2% faster (26.4x) |
| Home fully loaded | 660 ms | 607 ms | 8.0% faster (non-blocking UI) |
| First playable source | 760 ms | 162 ms | 78.7% faster (4.7x) |
| Stream resolution | 427 ms | 6 ms | 98.6% faster (71.2x) |
| Proxy first response | Not separately measured in live browser | Instrumented via `proxy_upstream_headers` | — |
| First media segment | Not measured (requires live browser) | Instrumented via `hls.js` + `WebPerfMonitor` | — |
| Browser playback start | Not measured (requires live browser) | Instrumented via `window.__cinovaPerf.playback` | — |
| HLS rewrite (200 segments) | 19.44 ms | 19.44 ms | Preserved (already < 20 ms) |
