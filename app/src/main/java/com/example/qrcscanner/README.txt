FULL WIFI BSSID/RSSI PREDICTION LOG VERSION

Each Locate by WiFi prediction writes ALL scanned access points to:
  wifi_prediction_scan_log.csv

CSV columns:
scan_id,timestamp,source,fresh_scan,ap_count,ap_index,bssid,rssi,ssid,frequency,predicted_floor,predicted_row,predicted_col,prediction_status

IMPORTANT:
- One prediction scan has one scan_id.
- Every scanned access point is a separate row.
- ap_index shows the AP order within that scan.
- Results are ordered strongest RSSI first.
- BSSID and RSSI are always explicit columns.
- The complete CSV can be exported with Export Prediction Log.
- Android Studio Logcat also prints every AP. Filter by tag: WifiPredictionScan

Example:
scan_id,...,ap_count,ap_index,bssid,rssi,...
abc123,...,3,1,28:9a:4b:c1:8f:10,-45,...
abc123,...,3,2,34:6e:91:7a:2c:81,-57,...
abc123,...,3,3,d2:45:be:18:90:fa,-69,...

All previous features remain included:
- persistent WiFi fingerprint database
- area ID shutdown CSV
- dynamic rerouting
- export and clear prediction log
