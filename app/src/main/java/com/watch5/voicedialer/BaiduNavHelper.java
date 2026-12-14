package com.watch5.voicedialer;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Baidu Place Suggestion API v2 + direct Baidu Map Watch navigation launcher.
 * Reads private Server AK from app-private filesDir/baidu_ak.txt (never hardcoded in source).
 */
public final class BaiduNavHelper {

    private static final String TAG = "Watch5VoiceDialer";
    private static final String AK_FILE = "baidu_ak.txt";
    private static final String BAIDU_WATCH_PKG = "com.baidu.BaiduMap.watch";

    private static volatile String sCachedCity = "";
    private static volatile double sCachedLat = Double.NaN;
    private static volatile double sCachedLng = Double.NaN;
    private static volatile long sCachedLocTimeMs = 0L;

    public static final class PoiCandidate {
        public final String name;
        public final String address;
        public final double lat;
        public final double lng;
        public final double distanceMeters;

        public PoiCandidate(String name, String address, double lat, double lng, double distanceMeters) {
            this.name = name;
            this.address = address;
            this.lat = lat;
            this.lng = lng;
            this.distanceMeters = distanceMeters;
        }

        public String formatDistance() {
            if (Double.isNaN(distanceMeters) || distanceMeters < 0) {
                return "";
            }
            if (distanceMeters < 1000.0) {
                return Math.round(distanceMeters) + "m";
            }
            return String.format(Locale.US, "%.1fkm", distanceMeters / 1000.0);
        }
    }

    public static final class SearchOutcome {
        public final List<PoiCandidate> candidates;
        public final String errorMessage;

        public SearchOutcome(List<PoiCandidate> candidates, String errorMessage) {
            this.candidates = candidates;
            this.errorMessage = errorMessage;
        }
    }

    public static String readPrivateAk(Context ctx) {
        File f = new File(ctx.getFilesDir(), AK_FILE);
        if (!f.exists() || f.length() == 0) {
            return "";
        }
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line = br.readLine();
            return line != null ? line.trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    public static SearchOutcome searchDestination(Context ctx, String query) {
        String ak = readPrivateAk(ctx);
        if (TextUtils.isEmpty(ak)) {
            return new SearchOutcome(new ArrayList<>(), "未配置百度 AK");
        }
        try {
            ensureApproxLocation(ak);
            String city = !TextUtils.isEmpty(sCachedCity) ? sCachedCity : "全国";
            List<PoiCandidate> list = querySuggestion(ak, query, city, sCachedLat, sCachedLng, true);
            if (list.isEmpty() && !"全国".equals(city)) {
                // Retry nationwide if not found in local city
                list = querySuggestion(ak, query, "全国", sCachedLat, sCachedLng, false);
            }
            return new SearchOutcome(list, null);
        } catch (Exception e) {
            Log.e(TAG, "Baidu POI search failed", e);
            return new SearchOutcome(new ArrayList<>(), "网络搜索失败");
        }
    }

    private static void ensureApproxLocation(String ak) {
        long now = System.currentTimeMillis();
        if (!TextUtils.isEmpty(sCachedCity) && !Double.isNaN(sCachedLat) && (now - sCachedLocTimeMs) < 15 * 60 * 1000L) {
            return;
        }
        try {
            String url = "https://api.map.baidu.com/location/ip?coor=bd09ll&ak=" + URLEncoder.encode(ak, "UTF-8");
            String body = httpGet(url, 5000);
            JSONObject root = new JSONObject(body);
            if (root.optInt("status", -1) == 0) {
                JSONObject content = root.optJSONObject("content");
                if (content != null) {
                    JSONObject addr = content.optJSONObject("address_detail");
                    if (addr != null) {
                        String city = addr.optString("city", "");
                        if (!TextUtils.isEmpty(city)) {
                            sCachedCity = city;
                        }
                    }
                    JSONObject pt = content.optJSONObject("point");
                    if (pt != null) {
                        double y = Double.parseDouble(pt.optString("y", "NaN"));
                        double x = Double.parseDouble(pt.optString("x", "NaN"));
                        if (!Double.isNaN(y) && !Double.isNaN(x)) {
                            sCachedLat = y;
                            sCachedLng = x;
                        }
                    }
                    sCachedLocTimeMs = now;
                    Log.i(TAG, "Baidu IP loc: city=" + sCachedCity + " lat=" + sCachedLat + " lng=" + sCachedLng);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Baidu IP loc fallback failed: " + e.getMessage());
        }
    }

    private static List<PoiCandidate> querySuggestion(
            String ak, String query, String region, double myLat, double myLng, boolean cityLimit) throws Exception {
        StringBuilder sb = new StringBuilder("https://api.map.baidu.com/place/v2/suggestion?output=json");
        sb.append("&query=").append(URLEncoder.encode(query, "UTF-8"));
        sb.append("&region=").append(URLEncoder.encode(region, "UTF-8"));
        sb.append("&city_limit=").append(cityLimit ? "true" : "false");
        if (!Double.isNaN(myLat) && !Double.isNaN(myLng)) {
            sb.append("&location=").append(String.format(Locale.US, "%.6f,%.6f", myLat, myLng));
        }
        sb.append("&ak=").append(URLEncoder.encode(ak, "UTF-8"));

        String body = httpGet(sb.toString(), 6000);
        JSONObject root = new JSONObject(body);
        if (root.optInt("status", -1) != 0) {
            Log.w(TAG, "Baidu suggestion status=" + root.optInt("status") + " msg=" + root.optString("message"));
            return new ArrayList<>();
        }
        JSONArray arr = root.optJSONArray("result");
        List<PoiCandidate> out = new ArrayList<>();
        if (arr == null) return out;

        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < arr.length() && out.size() < 5; i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            JSONObject loc = item.optJSONObject("location");
            if (loc == null || !loc.has("lat") || !loc.has("lng")) continue;
            double lat = loc.optDouble("lat", Double.NaN);
            double lng = loc.optDouble("lng", Double.NaN);
            if (Double.isNaN(lat) || Double.isNaN(lng)) continue;
            String name = item.optString("name", "").trim();
            String addr = item.optString("address", "").trim();
            if (TextUtils.isEmpty(name)) continue;
            String dedup = name + "|" + String.format(Locale.US, "%.4f,%.4f", lat, lng);
            if (!seen.add(dedup)) continue;
            double dist = (!Double.isNaN(myLat) && !Double.isNaN(myLng))
                    ? haversineMeters(myLat, myLng, lat, lng) : -1.0;
            out.add(new PoiCandidate(name, addr, lat, lng, dist));
        }
        return out;
    }

    public static boolean launchBaiduWatchNav(Context ctx, PoiCandidate poi, String mode) {
        try {
            String safeMode = ("walking".equals(mode) || "driving".equals(mode)) ? mode : "riding";
            String encodedName = URLEncoder.encode(poi.name, "UTF-8");
            String uriStr = String.format(
                    Locale.US,
                    "baidumap://map/direction?destination=latlng:%.6f,%.6f|name:%s&mode=%s&coord_type=bd09ll&src=com.watch5.voicedialer",
                    poi.lat, poi.lng, encodedName, safeMode
            );
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uriStr));
            intent.setPackage(BAIDU_WATCH_PKG);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Log.i(TAG, "Launching Baidu Watch nav: mode=" + safeMode + " poi=" + poi.name);
            ctx.startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch Baidu Map Watch", e);
            return false;
        }
    }

    private static String httpGet(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("User-Agent", "Watch5VoiceDialer/2.2");
            int code = conn.getResponseCode();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(
                            code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(),
                            StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
                return sb.toString();
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
