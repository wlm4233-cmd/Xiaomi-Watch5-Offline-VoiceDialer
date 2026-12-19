package com.watch5.voicedialer;
import android.content.*;
import android.content.pm.*;
import java.util.*;
final class AppLauncher {
    private static final Map<String,String> packages=new HashMap<>();
    static {
        packages.put("骑行","com.xiaomi.miwear.sports");
        packages.put("游泳","com.xiaomi.miwear.sports");
        packages.put("游水","com.xiaomi.miwear.sports");
        packages.put("跑步","com.xiaomi.miwear.sports");
        packages.put("运动记录","com.xiaomi.miwear.sports.record");
        packages.put("运动","com.xiaomi.miwear.sports");
        packages.put("锻炼","com.xiaomi.miwear.sports");
        packages.put("手电筒","com.xiaomi.miwear.flashlight");
        packages.put("手电","com.xiaomi.miwear.flashlight");
        packages.put("心率","com.xiaomi.miwear.heartrate");
        packages.put("血氧","com.xiaomi.miwear.oxygen");
        packages.put("闹钟","com.xiaomi.miwear.alarm");
        packages.put("倒计时","com.xiaomi.miwear.timer");
        packages.put("计时器","com.xiaomi.miwear.timer");
        packages.put("秒表","com.xiaomi.miwear.chronograph");
        packages.put("天气","com.xiaomi.miwear.weather");
        packages.put("指南针","com.xiaomi.miwear.compass");
        packages.put("录音","com.xiaomi.miwear.recorder");
        packages.put("微信","com.tencent.watchwechat");
        packages.put("支付宝","com.eg.android.AlipayGphone");
        packages.put("百度地图","com.baidu.BaiduMap.watch");
        packages.put("地图","com.baidu.BaiduMap.watch");
        packages.put("设置","com.xiaomi.miwear.settings");
        packages.put("睡眠","com.xiaomi.miwear.sleep");
        packages.put("日历","com.xiaomi.miwear.perpetual_calendar");
        packages.put("呼吸","com.xiaomi.miwear.breath");
        packages.put("心电","com.xiaomi.miwear.ecg");
        packages.put("压力","com.xiaomi.miwear.press");
        packages.put("谷歌语音","com.watch5.geminilive");

    }
    static boolean openExactLabel(Context ctx,String text){
        String s=text.replaceAll("[，。！？、,.!? ]","").replaceFirst("^(请)?(帮我|给我)?","");
        if(!s.matches("^(打开|启动|运行|进入).{2,24}")||s.matches(".*(不要|取消|然后|关掉|关闭|打电话|拨打|付款|转账|客厅|空调|灯|电视).*"))return false;
        String label=s.substring(2);
        if(label.equals("语音拨号"))return false;
        return open(ctx,label);
    }
    static boolean open(Context ctx,String name){
        try{
            PackageManager pm=ctx.getPackageManager();
            String pkg=packages.get(name);
            Intent it=pkg==null?null:pm.getLaunchIntentForPackage(pkg);
            if(it==null){
                Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                for(ResolveInfo item:pm.queryIntentActivities(query,0)){
                    if(!name.equalsIgnoreCase(String.valueOf(item.loadLabel(pm)).replace(" ",""))||ctx.getPackageName().equals(item.activityInfo.packageName))continue;
                    if(it!=null)return false;
                    it=new Intent(query).setClassName(item.activityInfo.packageName,item.activityInfo.name);
                }
            }
            if(it==null)return false;
            ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        }catch(RuntimeException ex){return false;}
    }
}
