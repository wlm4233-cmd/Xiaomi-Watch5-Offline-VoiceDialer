package com.watch5.voicedialer;

import java.util.*;
import java.util.regex.*;

final class VoiceCommand {
    final String action;
    final List<String> targets;
    final int temp;
    VoiceCommand(String a,int n,String... t) {
        action=a;temp=n;targets=Arrays.asList(t);
    }
    private static final Map<String,String> devices=new LinkedHashMap<>();
    private static final Map<String,String> apps=new LinkedHashMap<>();
    static {
        add("客厅灯","客厅全部灯","客厅所有灯","客厅的灯","厅里的灯");
        add("厨房灯","厨房所有灯","厨房全部灯");
        add("所有灯","全部灯","家里所有灯","家里全部灯");
        add("客厅大灯","客厅主灯","大灯","主灯");
        add("客厅中灯","中灯");
        add("客厅小灯","小灯","夜灯","氛围灯");
        add("厨房一号灯","一号灯","厨房一灯");
        add("厨房二号灯","二号灯","厨房二灯");
        add("排气扇","厨房排气扇","厨房排风扇","排风扇","换气扇","抽风机","排气山");
        add("招牌灯","门头灯","招牌");
        add("厅灯","大厅灯");
        add("厅空调","客厅空调","大厅空调");
        add("店空调","店里空调","店铺空调","甜品店空调");
        for(String tv:new String[]{"客厅电视","小米电视","康佳电视","小电视","中电视"})add(tv,tv+"机");
        for(String app:new String[]{"骑行","运动","跑步","游泳","游水","锻炼","运动记录","手电筒","手电","心率","血氧","闹钟","计时器","倒计时","秒表","天气","指南针","录音","微信","支付宝","百度地图","地图","设置","睡眠","日历","呼吸","心电","压力","谷歌语音"})apps.put(app,app);
        for(String key:new String[]{"户外骑行","骑车","自行车","骑单车","骑自行车","室内骑行","骑行运动"})apps.put(key,"骑行");
        apps.put("微心","微信");apps.put("微信手表版","微信");apps.put("支付保","支付宝");
    }
    static void add(String name,String... aliases){
        devices.put(name,name);
        for(String a:aliases)devices.put(a,name);
    }
    static String match(String q,Map<String,String> candidates){
        if(candidates.containsKey(q))return candidates.get(q);
        String p=NameMatcher.near(NameMatcher.sound(q));
        if(p.isEmpty())return null;
        String result=null;
        for(Map.Entry<String,String> item:candidates.entrySet()){
            if(item.getKey().length()!=q.length())continue;
            if(!NameMatcher.near(NameMatcher.sound(item.getKey())).equals(p))continue;
            if(result!=null&&!result.equals(item.getValue()))return null;
            result=item.getValue();
        }
        return result;
    }
    static String number(int i){
        String c="零一二三四五六七八九";
        return (i<20?"":c.substring(i/10,i/10+1))+"十"+(i%10==0?"":c.substring(i%10,i%10+1));
    }
    static VoiceCommand parse(String input){
        String s=input.replaceAll("[\\p{P}\\s　]","").replaceFirst("^(请|麻烦)?(帮我|给我|替我|我要|我想)?","")
            .replaceFirst("^(把|将)","").replaceFirst("(一下子|一下|吧|啊|呀|呗)$","");
        if(s.matches("^(打电话给|打给|拨打|呼叫|拨号给).+"))return null;
        s=s.replace("把客厅里","把客厅").replace("客厅里面","客厅").replace("客厅里","客厅")
            .replace("厨房里","厨房").replace("给打开","打开").replace("给关闭","关闭").replace("给关掉","关掉");
        boolean device=s.matches(".*(灯|登|电灯|空调|空条|电视|排气|排风|风扇|换气|抽风|米家|招牌|厨房|客厅|手电筒).*");
        if(s.matches("^(不要|别|不用|取消|不想|不需要).*(打开|开启|关闭|启动|进入|关掉|打电话|拨打|拨号).*"))
            return new VoiceCommand("retry",0);
        boolean command=s.matches("^(打开|开启|启动|进入|运行|开始|关闭|关掉|关上|开一下|关一下|开|关).+");
        VoiceCommand retry=new VoiceCommand("retry",0);
        if((device||command||s.endsWith("模式"))&&s.matches(".*(别|不|不要|取消|不用|先别|然后|再把|还是).*"))return retry;
        if(s.matches(".*(哪些灯|什么灯|灯亮着|灯开着|开了哪些|灯的状态|开关状态|灯光状态|灯状态|灯.*[吗没]|排气扇.*[吗没]).*"))
            return new VoiceCommand("status",0,"灯");
        s=s.replace("一下","").replaceFirst("^(家里|米家)的?","").replaceFirst("^把","")
            .replace("的","").replace("客厅里","客厅").replace("厅里","客厅").replace("1号","一号").replace("2号","二号")
            .replace("空条","空调").replace("客听","客厅").replace("电灯","灯");
        String appName=s.replaceFirst("^(打开|启动|进入|开启|开始|运行|开)","").replaceFirst("^(手表上|手表)","").replaceFirst("(模式|应用|软件)$","");
        if(command||s.endsWith("模式")||s.matches("骑行|游泳|跑步|运动|微信|支付宝")){
            String a=match(appName,apps);
            if(a!=null)return new VoiceCommand("app",0,a);
        }
        if(!device && s.startsWith("关") && s.length()<=3 && !s.startsWith("关闭") && !s.startsWith("关掉")
            && match(s.substring(1),devices)==null)return null;
        if(!device&&!command&&!s.endsWith("模式")&&!s.matches(".*(打开|关掉|关闭|开启)$"))return null;
        if(s.contains("模式"))return retry;
        s=s.replaceFirst("^(打开|开启|开动|开)把","打开");
        Matcher m=Pattern.compile("^(打开|开启|开|关闭|关掉|关上|关)(.+)$").matcher(s);
        String action=null;
        if(m.matches()){
            action=m.group(1).contains("关")?"off":"on";
            s=m.group(2);
        }else{
            m=Pattern.compile("^(.+?)(打开|开启|开|关闭|关掉|关上|关)$").matcher(s);
            if(m.matches()){
                action=m.group(2).contains("关")?"off":"on";
                s=m.group(1);
            }
        }
        int temp=0;
        if(!"off".equals(action)){
            for(int i=16;i<=30;i++){
                Matcher degrees=Pattern.compile("^(.*?空调)(?:调到|调成|设置为|设为|调至|设到|调)?(?:"+i+"|"+number(i)+")度$").matcher(s);
                if(degrees.matches()){temp=i;s=degrees.group(1);action="temp";break;}
            }
        }
        if(action==null)return retry;
        if(s.equals("空调"))return new VoiceCommand(action,temp,"厅空调","店空调");
        if(temp==0){
            if(s.matches("灯|登|灯光"))return new VoiceCommand(action,0,"客厅灯","厨房灯","厅灯","招牌灯");
            if(s.matches("电视机?"))return new VoiceCommand(action,0,"客厅电视","小米电视","康佳电视","小电视","中电视");
        }
        String t=match(s,devices);
        if(t==null||temp>0&&!t.endsWith("空调"))return retry;
        return new VoiceCommand(action,temp,t);
    }
}
