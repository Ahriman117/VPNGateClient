package com.persianverse.vpngate;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final String API = "https://www.vpngate.net/api/iphone/";
    private final ExecutorService worker = Executors.newFixedThreadPool(3);
    private final ArrayList<Server> servers = new ArrayList<>();
    private final Set<String> favorites = new HashSet<>();
    private LinearLayout list;
    private TextView status, count;
    private boolean onlyFavorites = false;
    private boolean autoMode = false;

    static class Server {
        String host, ip, country, countryCode, config;
        long speed;
        int ping, sessions;
        String key() { return ip == null ? host : ip; }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(9,11,18));
        getWindow().setNavigationBarColor(Color.rgb(9,11,18));
        favorites.addAll(getPreferences(0).getStringSet("favorites", new HashSet<>()));
        buildUi();
        loadServers();
    }

    private int dp(float n) { return (int)(n * getResources().getDisplayMetrics().density + .5f); }
    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t;
    }
    private GradientDrawableCompat bg(int color, int radius) { return new GradientDrawableCompat(color, dp(radius)); }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(16),dp(18),dp(16),dp(8)); root.setBackgroundColor(Color.rgb(9,11,18));
        TextView title = text("VPN GATE", 25, Color.WHITE); title.setTypeface(null, Typeface.BOLD);
        root.addView(title);
        TextView sub = text("کلاینت سرورهای عمومی • نسخه آزمایشی", 13, 0xFFAAA6BA); root.addView(sub);
        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(0,dp(16),0,dp(8));
        status = text("در حال دریافت سرورها…", 13, 0xFFB9B3CA); bar.addView(status, new LinearLayout.LayoutParams(0,dp(36),1));
        Button refresh = button("به‌روزرسانی"); refresh.setOnClickListener(v -> loadServers()); bar.addView(refresh);
        root.addView(bar);
        count = text("",12,0xFF9B96AA); root.addView(count);
        LinearLayout actions = new LinearLayout(this); actions.setPadding(0,dp(8),0,dp(8));
        Button best = button("بهترین سرور"); best.setOnClickListener(v -> connectBest()); actions.addView(best,new LinearLayout.LayoutParams(0,dp(44),1));
        Button fav = button("★ علاقه‌مندی‌ها"); fav.setOnClickListener(v -> { onlyFavorites=!onlyFavorites; render(); }); LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0,dp(44),1); fp.setMargins(dp(8),0,0,0); actions.addView(fav,fp);
        root.addView(actions);
        ScrollView scroll = new ScrollView(this); list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); scroll.addView(list); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView note = text("برای ایجاد تونل VPN، یک برنامه سازگار با OpenVPN (مانند OpenVPN Connect) باید نصب باشد. این نسخه پروفایل را به آن برنامه تحویل می‌دهد.", 11, 0xFFFFC977); note.setPadding(0,dp(10),0,dp(8)); root.addView(note);
        setContentView(root);
    }
    private Button button(String label) {
        Button b = new Button(this); b.setText(label); b.setTextColor(Color.WHITE); b.setTextSize(12); b.setAllCaps(false); b.setBackground(bg(0xFF5B35B1,14)); return b;
    }

    private void loadServers() {
        status.setText("در حال دریافت فهرست VPN Gate…");
        worker.execute(() -> {
            try {
                HttpURLConnection c=(HttpURLConnection)new URL(API).openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(20000); c.setRequestProperty("User-Agent","VPNGateClient/0.1");
                BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                String line; ArrayList<Server> fresh=new ArrayList<>();
                while((line=r.readLine())!=null) {
                    if(line.startsWith("#") || line.trim().isEmpty()) continue;
                    String[] f=parseCsv(line);
                    if(f.length<15 || f[0].equalsIgnoreCase("HostName")) continue;
                    try {
                        Server s=new Server(); s.host=f[0]; s.ip=f[1]; s.ping=(int)number(f[3]); s.speed=number(f[4]); s.country=f[5]; s.countryCode=f[6]; s.sessions=(int)number(f[7]); s.config=new String(Base64.getDecoder().decode(f[14]),StandardCharsets.UTF_8);
                        if(!s.config.isEmpty() && s.ip!=null && !s.ip.isEmpty()) fresh.add(s);
                    } catch(Exception ignored) {}
                }
                r.close(); c.disconnect();
                fresh.sort((a,b)->Long.compare(b.speed,a.speed));
                runOnUiThread(()->{ servers.clear(); servers.addAll(fresh); status.setText("فهرست به‌روز شد"); render(); });
            } catch(Exception e) { runOnUiThread(()->status.setText("خطا در دریافت سرورها؛ اتصال اینترنت را بررسی کن.")); }
        });
    }
    private long number(String s) { try{return Long.parseLong(s.trim());}catch(Exception e){return 0;} }
    private String[] parseCsv(String line) {
        ArrayList<String> out=new ArrayList<>(); StringBuilder b=new StringBuilder(); boolean q=false;
        for(int i=0;i<line.length();i++){ char ch=line.charAt(i); if(ch=='"'){ if(q && i+1<line.length() && line.charAt(i+1)=='"'){b.append('"');i++;} else q=!q; } else if(ch==','&&!q){out.add(b.toString());b.setLength(0);} else b.append(ch); }
        out.add(b.toString()); return out.toArray(new String[0]);
    }
    private void render() {
        list.removeAllViews(); int shown=0;
        for(Server s:servers) {
            if(onlyFavorites && !favorites.contains(s.key())) continue;
            shown++; LinearLayout card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setPadding(dp(14),dp(12),dp(14),dp(12)); card.setBackground(bg(0xFF171927,16));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2); cp.setMargins(0,dp(5),0,dp(5)); list.addView(card,cp);
            LinearLayout top=new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
            TextView name=text(flag(s.countryCode)+"  "+s.country,16,Color.WHITE); name.setTypeface(null,Typeface.BOLD); top.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            TextView star=text(favorites.contains(s.key())?"★":"☆",24,0xFFFFD166); star.setOnClickListener(v->{if(!favorites.add(s.key()))favorites.remove(s.key());getPreferences(0).edit().putStringSet("favorites",new HashSet<>(favorites)).apply();render();}); top.addView(star); card.addView(top);
            card.addView(text(s.ip+"  •  "+s.sessions+" اتصال",12,0xFFAAA6BA));
            card.addView(text("پینگ اعلامی: "+(s.ping>0?s.ping+" ms":"نامشخص")+"   |   سرعت: "+formatSpeed(s.speed),12,0xFFBDB6D4));
            Button connect=button("وارد کردن پروفایل و اتصال"); connect.setOnClickListener(v->openProfile(s)); LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,dp(42)); bp.topMargin=dp(8); card.addView(connect,bp);
        }
        count.setText("سرورهای OpenVPN: "+servers.size()+"   |   نمایش: "+shown);
        if(servers.isEmpty() && status.getText().toString().contains("به‌روز")) status.setText("سروری پیدا نشد.");
    }
    private String flag(String c) { if(c==null||c.length()!=2)return "🌐"; return new String(Character.toChars(0x1F1E6+c.toUpperCase().charAt(0)-'A'))+new String(Character.toChars(0x1F1E6+c.toUpperCase().charAt(1)-'A')); }
    private String formatSpeed(long bps) { if(bps<=0)return "نامشخص"; return String.format(Locale.US,"%.1f Mbps",bps/1000000.0); }
    private void connectBest() { if(servers.isEmpty()){status.setText("ابتدا فهرست سرورها را دریافت کن.");return;} Server best=servers.get(0); for(Server s:servers) if(s.ping>0 && (best.ping<=0 || s.ping<best.ping) && s.speed>1000000) best=s; openProfile(best); }
    private void openProfile(Server s) {
        worker.execute(()->{
            try {
                File dir=new File(getCacheDir(),"profiles"); if(!dir.exists())dir.mkdirs(); File file=new File(dir,"vpngate-"+s.ip.replace('.','_')+".ovpn");
                String cfg=s.config;
                if(!cfg.contains("auth-user-pass")) cfg += "\nauth-user-pass\n";
                FileOutputStream out=new FileOutputStream(file); out.write(cfg.getBytes(StandardCharsets.UTF_8)); out.close();
                runOnUiThread(()->{
                    try {
                        Uri uri=FileProvider.getUriForFile(this,getPackageName()+".provider",file);
                        Intent i=new Intent(Intent.ACTION_VIEW); i.setDataAndType(uri,"application/x-openvpn-profile"); i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        if(i.resolveActivity(getPackageManager())==null) { status.setText("برنامه OpenVPN سازگار نصب نیست؛ ابتدا OpenVPN Connect را نصب کن."); return; }
                        startActivity(i); status.setText("پروفایل "+s.country+" برای وارد کردن ارسال شد.");
                    } catch(Exception e){ status.setText("باز کردن پروفایل ناموفق بود."); }
                });
            } catch(Exception e){runOnUiThread(()->status.setText("ساخت پروفایل ناموفق بود."));}
        });
    }
    @Override protected void onDestroy(){super.onDestroy();worker.shutdownNow();}

    // Small rounded background helper to avoid an extra UI dependency.
    static class GradientDrawableCompat extends android.graphics.drawable.GradientDrawable {
        GradientDrawableCompat(int color,int radius){setColor(color);setCornerRadius(radius);}
    }
}
