package com.watch5.voicedialer;

import android.content.Context;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.text.TextUtils;

import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mandarin phone-number + contact short-code (11/22/33/66/77/88/99) + pinyin name parser.
 */
public final class DialCommandParser {

    public static final class ContactEntry {
        public final String displayName;
        public final String shortCodePrefix;
        public final String pureName;
        public final String purePinyin;
        public final String fuzzyPinyin;
        public final String phoneNumber;

        public ContactEntry(String displayName, String shortCodePrefix, String pureName,
                            String purePinyin, String fuzzyPinyin, String phoneNumber) {
            this.displayName = displayName;
            this.shortCodePrefix = shortCodePrefix;
            this.pureName = pureName;
            this.purePinyin = purePinyin;
            this.fuzzyPinyin = fuzzyPinyin;
            this.phoneNumber = phoneNumber;
        }
    }

    public static final class ParseResult {
        public final String displayName;
        public final String phoneNumber;
        public final boolean blockedEmergency;
        public final boolean autoDial;

        public ParseResult(String displayName, String phoneNumber, boolean blockedEmergency, boolean autoDial) {
            this.displayName = displayName;
            this.phoneNumber = phoneNumber;
            this.blockedEmergency = blockedEmergency;
            this.autoDial = autoDial;
        }
    }

    public static final class NavIntent {
        public final String destination;
        public final String mode;      // "riding", "walking", "driving"
        public final String modeLabel; // "骑行", "步行", "开车"

        public NavIntent(String destination, String mode, String modeLabel) {
            this.destination = destination;
            this.mode = mode;
            this.modeLabel = modeLabel;
        }
    }

    private static final String[] WALK_TRIGGERS = {
            "步行导航去", "步行导航到", "步行导航", "步行去", "步行到",
            "走路导航去", "走路导航到", "走路去", "走路到", "走去"
    };
    private static final String[] DRIVE_TRIGGERS = {
            "开车导航去", "开车导航到", "开车导航", "开车去", "开车到",
            "驾车导航去", "驾车导航到", "驾车导航", "驾车去", "驾车到"
    };
    private static final String[] RIDE_TRIGGERS = {
            "骑行导航去", "骑行导航到", "骑行导航", "骑行去", "骑行到",
            "骑车导航去", "骑车导航到", "骑车导航", "骑车去", "骑车到",
            "导航去", "导航到", "导航", "带我去"
    };

    public static NavIntent parseNavigation(String rawText) {
        if (TextUtils.isEmpty(rawText)) {
            return null;
        }
        String s = rawText.replaceAll("[\\s，。！？、,.!?~～\\-]", "");
        for (String lead : new String[]{"请帮我", "帮我", "我要", "我想", "小爱同学", "小爱", "给我", "请"}) {
            if (s.startsWith(lead)) {
                s = s.substring(lead.length());
            }
        }
        for (String t : WALK_TRIGGERS) {
            int idx = s.indexOf(t);
            if (idx >= 0) {
                String dest = cleanNavDest(s.substring(idx + t.length()));
                if (dest.length() >= 2) return new NavIntent(dest, "walking", "步行");
            }
        }
        for (String t : DRIVE_TRIGGERS) {
            int idx = s.indexOf(t);
            if (idx >= 0) {
                String dest = cleanNavDest(s.substring(idx + t.length()));
                if (dest.length() >= 2) return new NavIntent(dest, "driving", "开车");
            }
        }
        for (String t : RIDE_TRIGGERS) {
            int idx = s.indexOf(t);
            if (idx >= 0) {
                String dest = cleanNavDest(s.substring(idx + t.length()));
                if (dest.length() >= 2) return new NavIntent(dest, "riding", "骑行");
            }
        }
        return null;
    }

    private static String cleanNavDest(String dest) {
        if (dest == null) return "";
        String d = dest.trim();
        for (String lead : new String[]{"去", "到", "往", "一下"}) {
            if (d.startsWith(lead) && d.length() > lead.length() + 1) {
                d = d.substring(lead.length());
            }
        }
        return d.trim();
    }

    private static final Pattern LEADING_DIGITS = Pattern.compile("^(\\d{2,6})\\s*(.*)$");

    private static final Set<String> EMERGENCY_NUMBERS = new HashSet<>(Arrays.asList(
            "110", "119", "120", "122", "911", "112", "999"
    ));

    private static final Map<Character, Character> CN_DIGIT_MAP = new HashMap<>();
    static {
        for (char c : new char[]{'零', '〇', '洞', '灵', '林', '铃', '陵'}) CN_DIGIT_MAP.put(c, '0');
        for (char c : new char[]{'一', '幺', '妖', '腰', '衣', '依', '医', '以', '意', '伊'}) CN_DIGIT_MAP.put(c, '1');
        for (char c : new char[]{'二', '两', '儿', '耳', '尔', '而', '呃', '额', '饿'}) CN_DIGIT_MAP.put(c, '2');
        for (char c : new char[]{'三', '散', '山', '伞', '衫'}) CN_DIGIT_MAP.put(c, '3');
        for (char c : new char[]{'四', '寺', '似', '是', '事', '死', '思', '丝'}) CN_DIGIT_MAP.put(c, '4');
        for (char c : new char[]{'五', '武', '午', '无', '舞', '物', '屋', '误'}) CN_DIGIT_MAP.put(c, '5');
        for (char c : new char[]{'六', '陆', '流', '留', '柳', '溜'}) CN_DIGIT_MAP.put(c, '6');
        for (char c : new char[]{'七', '期', '妻', '欺', '起', '气', '齐', '其'}) CN_DIGIT_MAP.put(c, '7');
        for (char c : new char[]{'八', '吧', '把', '巴', '爸', '拔', '罢'}) CN_DIGIT_MAP.put(c, '8');
        for (char c : new char[]{'九', '久', '酒', '就', '旧', '救', '究'}) CN_DIGIT_MAP.put(c, '9');
    }

    private static final String[] COMMAND_WORDS = {
            "请帮我", "帮我", "我要", "我想", "小爱同学", "小爱",
            "拨打电话给", "拨打电话", "打电话给", "打电话", "打个电话给", "打个电话",
            "拨打", "呼叫", "拨号", "打给", "电话号码", "手机号", "电话", "号码", "一下", "给我", "给", "请"
    };

    private static final HanyuPinyinOutputFormat PINYIN_FMT = new HanyuPinyinOutputFormat();
    static {
        PINYIN_FMT.setCaseType(HanyuPinyinCaseType.LOWERCASE);
        PINYIN_FMT.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
        PINYIN_FMT.setVCharType(HanyuPinyinVCharType.WITH_V);
    }

    public static List<ContactEntry> loadContacts(Context context) {
        List<ContactEntry> list = new ArrayList<>();
        String[] projection = new String[]{
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
        };
        try (Cursor cursor = context.getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection, null, null, null)) {
            if (cursor == null) {
                return list;
            }
            int nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
            int numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
            Set<String> seen = new HashSet<>();
            while (cursor.moveToNext()) {
                String name = nameIdx >= 0 ? cursor.getString(nameIdx) : null;
                String rawNum = numIdx >= 0 ? cursor.getString(numIdx) : null;
                if (TextUtils.isEmpty(name) || TextUtils.isEmpty(rawNum)) {
                    continue;
                }
                String cleanNum = rawNum.replaceAll("[^0-9+*#]", "");
                if (cleanNum.isEmpty()) {
                    continue;
                }
                String trimmedName = name.trim();
                String key = trimmedName + "|" + cleanNum;
                if (!seen.add(key)) {
                    continue;
                }
                String prefix = "";
                String pure = trimmedName;
                Matcher m = LEADING_DIGITS.matcher(trimmedName);
                if (m.matches()) {
                    String rest = m.group(2) != null ? m.group(2).trim() : "";
                    if (!rest.isEmpty() && !Character.isDigit(rest.charAt(0))) {
                        prefix = m.group(1);
                        pure = rest;
                    }
                }
                String py = toPinyin(pure);
                list.add(new ContactEntry(trimmedName, prefix, pure, py, normalizeFuzzy(py), cleanNum));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private static final String CONTACTS_CACHE_FILE = "contacts_cache_v1.tsv";

    public static List<ContactEntry> loadContactsFromCache(Context context) {
        List<ContactEntry> list = new ArrayList<>();
        File f = new File(context.getFilesDir(), CONTACTS_CACHE_FILE);
        if (!f.exists() || f.length() == 0) {
            return list;
        }
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split("\t", -1);
                if (parts.length == 6) {
                    list.add(new ContactEntry(parts[0], parts[1], parts[2], parts[3], parts[4], parts[5]));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static void saveContactsToCache(Context context, List<ContactEntry> contacts) {
        if (contacts == null) {
            return;
        }
        File dst = new File(context.getFilesDir(), CONTACTS_CACHE_FILE);
        File tmp = new File(context.getFilesDir(), CONTACTS_CACHE_FILE + ".tmp");
        try (BufferedWriter bw = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
            for (ContactEntry c : contacts) {
                bw.write(sanitizeTab(c.displayName));
                bw.write('\t');
                bw.write(sanitizeTab(c.shortCodePrefix));
                bw.write('\t');
                bw.write(sanitizeTab(c.pureName));
                bw.write('\t');
                bw.write(sanitizeTab(c.purePinyin));
                bw.write('\t');
                bw.write(sanitizeTab(c.fuzzyPinyin));
                bw.write('\t');
                bw.write(sanitizeTab(c.phoneNumber));
                bw.newLine();
            }
            bw.flush();
            if (dst.exists()) {
                dst.delete();
            }
            tmp.renameTo(dst);
        } catch (Exception ignored) {
        }
    }

    private static String sanitizeTab(String s) {
        if (s == null) return "";
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    public static String extractAllDigits(String rawText) {
        if (TextUtils.isEmpty(rawText)) {
            return "";
        }
        String cleaned = stripCommandWords(rawText);
        if ("ie".equalsIgnoreCase(cleaned) || "yi".equalsIgnoreCase(cleaned)) {
            return "11";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cleaned.length(); i++) {
            char ch = cleaned.charAt(i);
            if (ch >= '0' && ch <= '9') {
                sb.append(ch);
            } else {
                Character mapped = CN_DIGIT_MAP.get(ch);
                if (mapped != null) {
                    sb.append(mapped);
                }
            }
        }
        return sb.toString();
    }

    public static String stripCommandWords(String rawText) {
        if (TextUtils.isEmpty(rawText)) {
            return "";
        }
        String cleaned = rawText.replaceAll("[\\s，。！？、,.!?~～\\-]", "");
        for (String w : COMMAND_WORDS) {
            cleaned = cleaned.replace(w, "");
        }
        return cleaned.trim();
    }

    public static boolean isCompleteMobileNumber(String digits) {
        if (digits == null || digits.length() != 11) {
            return false;
        }
        char c0 = digits.charAt(0);
        char c1 = digits.charAt(1);
        return c0 == '1' && c1 >= '3' && c1 <= '9';
    }

    public static ParseResult parse(String rawText, List<ContactEntry> contacts) {
        if (TextUtils.isEmpty(rawText)) {
            return null;
        }
        String cleaned = stripCommandWords(rawText);
        String digits = extractAllDigits(rawText);

        // 1. Complete 11-digit mobile number -> direct instant auto-dial
        if (isCompleteMobileNumber(digits)) {
            return new ParseResult(null, digits, false, true);
        }

        // 2. Direct Chinese name exact match (frequent contacts with shortCodePrefix auto-dial; others manual confirm)
        if (!TextUtils.isEmpty(cleaned) && contacts != null) {
            for (ContactEntry c : contacts) {
                if (c.displayName.equals(cleaned) || c.pureName.equals(cleaned)) {
                    return checkEmergency(c.displayName, c.phoneNumber, !c.shortCodePrefix.isEmpty());
                }
            }
        }

        // 3. Short number (2~6 digits) -> match frequent contact short-code prefix (11/22/33/66/77/88/99) -> instant auto-dial!
        if (digits.length() >= 2 && digits.length() <= 6 && contacts != null) {
            for (ContactEntry c : contacts) {
                if (!c.shortCodePrefix.isEmpty() && c.shortCodePrefix.equals(digits)) {
                    return checkEmergency(c.displayName, c.phoneNumber, true);
                }
            }
            for (ContactEntry c : contacts) {
                if (c.phoneNumber.equals(digits)) {
                    return checkEmergency(c.displayName, c.phoneNumber, !c.shortCodePrefix.isEmpty());
                }
            }
        }

        // 4. Mandarin Pinyin contact name match (frequent contacts auto-dial; others manual confirm)
        if (!TextUtils.isEmpty(cleaned) && contacts != null) {
            if (cleaned.length() >= 2) {
                for (ContactEntry c : contacts) {
                    if (c.pureName.length() >= 2 && (cleaned.contains(c.pureName) || c.pureName.contains(cleaned))) {
                        return checkEmergency(c.displayName, c.phoneNumber, !c.shortCodePrefix.isEmpty());
                    }
                }
            }
            String candPy = toPinyin(cleaned);
            String candFuzzy = normalizeFuzzy(candPy);
            if (candPy.length() >= 4) {
                for (ContactEntry c : contacts) {
                    if (c.purePinyin.isEmpty()) continue;
                    if (c.purePinyin.equals(candPy) || c.fuzzyPinyin.equals(candFuzzy)) {
                        return checkEmergency(c.displayName, c.phoneNumber, !c.shortCodePrefix.isEmpty());
                    }
                }
            }
        }

        // 5. Fallback: standard 5~15 digit hotline / landline -> manual confirm
        if (digits.length() >= 3 && EMERGENCY_NUMBERS.contains(digits)) {
            return new ParseResult("紧急号码已拦截", digits, true, false);
        }
        if (digits.length() >= 5 && digits.length() <= 15) {
            return new ParseResult(null, digits, false, false);
        }

        return null;
    }

    private static ParseResult checkEmergency(String name, String number, boolean autoDial) {
        if (EMERGENCY_NUMBERS.contains(number)) {
            return new ParseResult("紧急号码已拦截", number, true, false);
        }
        return new ParseResult(name, number, false, autoDial);
    }

    public static String toPinyin(String input) {
        if (TextUtils.isEmpty(input)) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fa5') {
                try {
                    String[] arr = PinyinHelper.toHanyuPinyinStringArray(c, PINYIN_FMT);
                    if (arr != null && arr.length > 0) sb.append(arr[0]);
                } catch (Exception ignored) {
                }
            } else if (Character.isLetter(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static String normalizeFuzzy(String py) {
        return py.toLowerCase(Locale.ROOT)
                .replace("zh", "z")
                .replace("ch", "c")
                .replace("sh", "s")
                .replace("ang", "an")
                .replace("eng", "en")
                .replace("ing", "in")
                .replace('l', 'n');
    }

    private static int levenshtein(String a, String b) {
        int m = a.length(), n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            for (int j = 1; j <= n; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = curr; curr = tmp;
        }
        return prev[n];
    }

    public static String formatPhone(String digits) {
        if (TextUtils.isEmpty(digits)) return "";
        if (digits.length() == 11 && digits.startsWith("1")) {
            return digits.substring(0, 3) + " " + digits.substring(3, 7) + " " + digits.substring(7);
        }
        return digits;
    }
}
