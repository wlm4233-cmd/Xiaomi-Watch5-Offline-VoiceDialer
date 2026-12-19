package com.watch5.voicedialer;
import java.util.*;
import net.sourceforge.pinyin4j.PinyinHelper;

final class NameMatcher {
    static final int NEAR = 4;
    final String raw, name, code, py;
    int best = 99;
    final Map<String,String> hits = new LinkedHashMap<>();
    private static final Map<Character,String> cache = new java.util.concurrent.ConcurrentHashMap<>();

    NameMatcher(String query) {
        raw = clean(query);
        name = raw.replaceFirst("^[0-9]{1,6}(?=\\p{IsHan})", "");
        code = raw.substring(0, raw.length()-name.length());
        py = sound(name);
    }

    static String clean(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[\\s　_·.\\-]+", "");
    }

    static String sound(String s) {
        if (s.length()<2 || s.length()>32 || !s.matches("\\p{IsHan}+")) return "";
        StringBuilder b = new StringBuilder();
        for(char c:s.toCharArray()) {
            String v = cache.computeIfAbsent(c, x -> {
                if(x=='莜') return "you";
                String[] p = PinyinHelper.toHanyuPinyinStringArray(x);
                return p==null || p.length==0 ? "" : p[0].replaceAll("[0-9]", "");
            });
            if(v.isEmpty()) return "";
            b.append(v).append('/');
        }
        return b.toString();
    }

    static String near(String p) {
        return p.replace("zh","z").replace("ch","c").replace("sh","s")
            .replace("ang","an").replace("eng","en").replace("ing","in");
    }

    void add(String display,String number) {
        if(raw.isEmpty() || number.isEmpty()) return;
        String full=clean(display);
        if(full.isEmpty()) return;
        String bare=full.replaceFirst("^[0-9]{1,6}(?=\\p{IsHan})", "");
        String prefix=full.substring(0,full.length()-bare.length());
        int rank;
        if(raw.equals(full)) rank=0;
        else if(raw.matches("[0-9]+")) {
            if(!raw.equals(full.replaceFirst("^([0-9]+).*", "$1")) || !Character.isDigit(full.charAt(0))) return;
            rank=1;
        } else {
            if(!code.isEmpty() && !code.equals(prefix)) return;
            if(name.equals(bare)) rank=1;
            else {
                String target=py.isEmpty() || name.length()!=bare.length() ? "" : sound(bare);
                if(!target.isEmpty() && py.equals(target)) rank=2;
                else if(!target.isEmpty() && near(py).equals(near(target))) rank=NEAR;
                else if(name.length()>=2 && bare.length()>=2 && (bare.contains(name)||name.contains(bare))) rank=5;
                else return;
            }
        }
        if(rank<best){ hits.clear(); best=rank; }
        if(rank==best) hits.put(number,display);
    }

    String choices() {
        List<String> labels=new ArrayList<>();
        for(Map.Entry<String,String> e:hits.entrySet()){
            String n=e.getKey();
            labels.add(e.getValue()+" 尾号"+n.substring(Math.max(0,n.length()-4)));
            if(labels.size()==4) break;
        }
        return String.join("、",labels);
    }
}
