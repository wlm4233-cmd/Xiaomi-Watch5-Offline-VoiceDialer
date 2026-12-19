package com.watch5.voicedialer;

import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.*;
import okhttp3.*;
import org.json.JSONObject;

final class HomeClient {
    private volatile Call current;
    private volatile boolean stopped;
    void cancel(){ stopped=true; Call c=current; if(c!=null)c.cancel(); }

    private static boolean localWifi(String ip) throws SocketException {
        if(!ip.matches("[0-9]{1,3}([.][0-9]{1,3}){3}"))return false;
        String prefix=ip.substring(0,ip.lastIndexOf('.')+1);
        for(NetworkInterface nic:Collections.list(NetworkInterface.getNetworkInterfaces())){
            if(!nic.getName().startsWith("wlan")||!nic.isUp())continue;
            for(InetAddress addr:Collections.list(nic.getInetAddresses()))
                if(addr.getHostAddress().startsWith(prefix))return true;
        }
        return false;
    }
    String control(File dir,String target,String action,int temp) throws Exception {
        Properties p=new Properties();
        File f=new File(dir,"mijia.properties");
        if(!f.isFile())return "请先配置米家连接";
        try(InputStream in=new FileInputStream(f)){p.load(in);}
        String token=p.getProperty("token","").trim();
        String pin=p.getProperty("cert_sha256","").trim();
        String host=p.getProperty("host","").trim();
        if(!token.matches("[a-fA-F0-9]{64}") || !pin.matches("[a-fA-F0-9]{64}") || !host.matches("[a-zA-Z0-9.-]+"))return "米家配置不完整";
        X509TrustManager tm=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] chain,String type) throws java.security.cert.CertificateException{
                throw new java.security.cert.CertificateException();
            }
            public void checkServerTrusted(X509Certificate[] chain,String type) throws java.security.cert.CertificateException{
                if(chain==null||chain.length==0)throw new java.security.cert.CertificateException();
                chain[0].checkValidity();
                try {
                    StringBuilder b=new StringBuilder();
                    for(byte x:MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()))b.append(String.format(Locale.ROOT,"%02x",x&255));
                    if(!pin.equalsIgnoreCase(b.toString()))throw new java.security.cert.CertificateException("pin");
                }catch(NoSuchAlgorithmException e){throw new java.security.cert.CertificateException(e);}
            }
        };
        SSLContext ssl=SSLContext.getInstance("TLS");
        ssl.init(null,new TrustManager[]{tm},null);
        String lanIp=p.getProperty("lan_ip","").trim();
        int port=Integer.parseInt(p.getProperty("port","443").trim());
        if(port<1||port>65535)return "请检查米家端口";
        boolean lan=localWifi(lanIp);
        OkHttpClient.Builder builder=new OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
            .sslSocketFactory(ssl.getSocketFactory(),tm)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(4,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS).callTimeout(18,TimeUnit.SECONDS);
        if(lan)builder.dns(h->Collections.singletonList(InetAddress.getByName(lanIp)));
        OkHttpClient client=builder.build();
        HttpUrl url=new HttpUrl.Builder().scheme("https").host(host).port(port).addPathSegment("mijia")
            .addQueryParameter("action",action).addQueryParameter("target",target)
            .addQueryParameter("temp",String.valueOf(temp)).build();
        Request req=new Request.Builder().url(url).header("X-Watch-Token",token).build();
        current=client.newCall(req);
        try{
            if(stopped)return "已取消";
            try(Response r=current.execute()){
                if(!r.isSuccessful()||r.body()==null)return "米家未确认，请检查连接";
                JSONObject data=new JSONObject(r.body().string());
                JSONObject st=data.optJSONObject("status");
                if(st!=null){
                    List<String> on=new ArrayList<>();int unknown=0;
                    for(Iterator<String> it=st.keys();it.hasNext();){
                        String name=it.next();
                        if(st.isNull(name))unknown++;
                        else if(st.optBoolean(name))on.add(name);
                    }
                    return (on.isEmpty()?"未查到开启的开关":"开启："+String.join("、",on))+(unknown==0?"":"，"+unknown+"个未知");
                }
                return data.optString("result","设备状态未确认");
            }
        }finally{
            current=null;
            client.connectionPool().evictAll();
            client.dispatcher().executorService().shutdown();
        }
    }
}
