package de.blinkt.openvpn.activities;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.*;

public class VpnGateActivity extends Activity implements VpnStatus.StateListener {
    static final int BG = 0xFF07060F, CARD = 0xFF15102B, CYAN = 0xFF00F0FF, PINK = 0xFFFF2BD6;
    LinearLayout list;
    TextView status;
    String pending;
    SharedPreferences prefs;
    Power power;
    android.app.Dialog servers;
    Button bypass;
    final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
    final List<String> configs = new ArrayList<>();
    int next;
    boolean auto;
    final Runnable tryNext = () -> {
        if (!auto) return;
        if (next >= Math.min(configs.size(), 30)) { stopAuto("هیچ سروری وصل نشد"); return; }
        connect(configs.get(next++));
    };

    void stopAuto(String text) {
        auto = false;
        timer.removeCallbacksAndMessages(null);
        if (power.state == 1) power.set(0, "اتصال خودکار");
        if (text != null) status.setText(text);
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("vpngate", 0);
        LinearLayout root = page();
        getWindow().setNavigationBarColor(BG);
        if (android.os.Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        TextView title = label("CYBER//GATE", 30, CYAN);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setGravity(17);
        title.setLetterSpacing(0.15f);
        title.setShadowLayer(24, 0, 0, CYAN);
        root.addView(title);
        power = new Power(this);
        power.setOnClickListener(v -> {
            if (auto || power.state != 0) { stopAuto("متوقف شد"); disconnect(); return; }
            auto = true;
            next = 0;
            power.set(1, "توقف");
            tryNext.run();
        });
        int size = (int) (240 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(size, size);
        pp.gravity = 1;
        root.addView(power, pp);
        status = label("آماده", 16, PINK);
        status.setGravity(17);
        root.addView(status);
        root.addView(button("☰  لیست سرورها", CYAN, v -> servers.show()));
        bypass = button("", PINK, v -> chooseApps());
        root.addView(bypass);
        countBypass();
        LinearLayout page = page();
        page.addView(button("⟳ به‌روزرسانی سرورها", CYAN, v -> load()));
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(1);
        list.setLayoutAnimation(new android.view.animation.LayoutAnimationController(
                android.view.animation.AnimationUtils.loadAnimation(this, android.R.anim.slide_in_left), 0.12f));
        sv.addView(list);
        page.addView(sv);
        servers = new android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar);
        servers.setContentView(page);
        servers.setOnShowListener(d -> list.startLayoutAnimation());
        for (int k = 0; k < root.getChildCount(); k++) {
            View c = root.getChildAt(k);
            c.setAlpha(0);
            c.setTranslationY(80);
            c.animate().alpha(1).translationY(0).setStartDelay(k * 120L).setDuration(450);
        }
        setContentView(root);
        VpnStatus.addStateListener(this);
        show(prefs.getString("csv", ""));
        load();
    }

    LinearLayout page() {
        LinearLayout x = new LinearLayout(this);
        x.setOrientation(1);
        x.setBackgroundColor(BG);
        x.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(32, in.getSystemWindowInsetTop() + 24, 32, in.getSystemWindowInsetBottom() + 16);
            return in;
        });
        return x;
    }

    void countBypass() {
        int n = prefs.getStringSet("bypass", new HashSet<>()).size();
        bypass.setText("⇄  برنامه‌های خارج از تونل (" + n + ")");
    }

    static boolean iranian(String pkg, String name) {
        if (pkg.startsWith("ir.") || pkg.contains(".ir.")) return true;
        for (String k : new String[]{"cab.snapp", "com.digikala", "com.farsitel.bazaar", "app.rbmain.a",
                "com.samanpr", "com.myirancell", "com.adpdigital", "com.sheypoor", "com.aparat", "com.tosan"})
            if (pkg.startsWith(k)) return true;
        return name.matches(".*[\\u0600-\\u06FF].*");
    }

    void chooseApps() {
        android.content.pm.PackageManager pm = getPackageManager();
        Set<String> saved = prefs.getStringSet("bypass", new HashSet<>());
        List<String[]> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            android.content.pm.ApplicationInfo a = r.activityInfo.applicationInfo;
            if (a.packageName.equals(getPackageName()) || !seen.add(a.packageName)) continue;
            String name = a.loadLabel(pm).toString();
            boolean ir = (a.flags & 1) == 0 && iranian(a.packageName, name);
            apps.add(new String[]{a.packageName, name, ir ? "1" : "0"});
        }
        apps.sort((x, y) -> x[2].equals(y[2]) ? x[1].compareToIgnoreCase(y[1]) : y[2].compareTo(x[2]));
        String[] names = new String[apps.size()];
        boolean[] on = new boolean[apps.size()];
        for (int k = 0; k < names.length; k++) {
            String[] a = apps.get(k);
            names[k] = a[1] + (a[2].equals("1") ? "  🇮🇷" : "");
            on[k] = saved.contains(a[0]);
        }
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("بدون VPN کار کنند")
                .setMultiChoiceItems(names, on, (x, k, v) -> on[k] = v)
                .setNeutralButton("انتخاب ایرانی‌ها", null)
                .setPositiveButton("ذخیره", (x, w) -> {
                    Set<String> out = new HashSet<>();
                    for (int k = 0; k < on.length; k++) if (on[k]) out.add(apps.get(k)[0]);
                    prefs.edit().putStringSet("bypass", out).apply();
                    countBypass();
                    status.setText("از اتصال بعدی اعمال می‌شود");
                }).show();
        d.getButton(-3).setOnClickListener(v -> {
            for (int k = 0; k < on.length; k++)
                if (apps.get(k)[2].equals("1")) { on[k] = true; d.getListView().setItemChecked(k, true); }
        });
    }

    static class Power extends View {
        int state;
        String text = "اتصال خودکار";
        final android.graphics.Paint paint = new android.graphics.Paint(1);
        Power(android.content.Context c) { super(c); }
        void set(int s, String t) { state = s; text = t; invalidate(); }

        @Override protected void onDraw(android.graphics.Canvas c) {
            float m = getWidth() / 2f, r = m * 0.68f;
            float t = android.os.SystemClock.uptimeMillis() % 2000 / 2000f;
            int color = state == 2 ? 0xFF39FF88 : state == 1 ? CYAN : PINK;
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setColor(color);
            for (int k = 0; k < 2; k++) {
                float q = (t + k / 2f) % 1;
                paint.setStrokeWidth(5);
                paint.setAlpha((int) (140 * (1 - q)));
                c.drawCircle(m, m, r + (m - r - 5) * q, paint);
            }
            paint.setAlpha(255);
            paint.setStrokeWidth(12);
            if (state == 1) {
                for (int k = 0; k < 3; k++)
                    c.drawArc(m - r, m - r, m + r, m + r, t * 360 + k * 120, 70, false, paint);
            } else c.drawCircle(m, m, r, paint);
            float i = r * 0.22f, y = m - r * 0.2f;
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            c.drawArc(m - i, y - i, m + i, y + i, -60, 300, false, paint);
            c.drawLine(m, y - i * 1.35f, m, y - i * 0.2f, paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            paint.setTextSize(r * 0.18f);
            c.drawText(text, m, m + r * 0.45f, paint);
            postInvalidateOnAnimation();
        }
    }

    void disconnect() {
        startActivity(new Intent(this, DisconnectVPN.class));
    }

    @Override protected void onDestroy() {
        timer.removeCallbacksAndMessages(null);
        VpnStatus.removeStateListener(this);
        super.onDestroy();
    }

    TextView label(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(8, 8, 8, 8);
        return t;
    }

    Button button(String s, int color, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(s);
        x.setAllCaps(false);
        x.setTextColor(color);
        GradientDrawable d = new GradientDrawable();
        d.setColor(CARD);
        d.setStroke(3, color);
        d.setCornerRadius(12);
        x.setBackground(d);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, 8, 0, 8);
        x.setLayoutParams(p);
        x.setOnClickListener(l);
        return x;
    }

    String fetch(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            return o.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    void load() {
        status.setText("در حال دریافت…");
        new Thread(() -> {
            List<String> bases = new ArrayList<>();
            bases.add("https://www.vpngate.net/");
            bases.addAll(prefs.getStringSet("mirrors", new HashSet<>()));
            for (String base : bases) {
                try {
                    String csv = fetch(base + "api/iphone/");
                    if (!csv.contains("OpenVPN_ConfigData")) continue;
                    prefs.edit().putString("csv", csv).apply();
                    runOnUiThread(() -> { show(csv); status.setText("لیست به‌روز شد"); });
                    try {
                        Matcher m = Pattern.compile("http://[0-9.]+:[0-9]+/").matcher(fetch(base + "en/sites.aspx"));
                        Set<String> found = new HashSet<>();
                        while (m.find()) found.add(m.group());
                        if (!found.isEmpty()) prefs.edit().putStringSet("mirrors", found).apply();
                    } catch (Exception ignored) {}
                    return;
                } catch (Exception ignored) {}
            }
            runOnUiThread(() -> status.setText("دریافت ناموفق؛ لیست ذخیره‌شده نمایش داده می‌شود"));
        }).start();
    }

    void show(String csv) {
        list.removeAllViews();
        configs.clear();
        List<String[]> rows = new ArrayList<>();
        for (String line : csv.split("\r?\n")) {
            String[] f = line.split(",");
            if (!line.startsWith("*") && !line.startsWith("#") && f.length >= 15) rows.add(f);
        }
        // Volunteer servers first: the official 219.100.37.x range is the easiest to block.
        rows.sort(Comparator.comparingInt((String[] f) -> f[1].startsWith("219.100.37.") ? 1 : 0));
        List<String> udp = new ArrayList<>();
        for (String[] f : rows) {
            try {
                String cfg = new String(Base64.decode(f[f.length - 1].trim(), Base64.DEFAULT), "UTF-8");
                boolean tcp = cfg.contains("\nproto tcp");
                if (tcp) configs.add(cfg); else udp.add(cfg);
                long mbps = Long.parseLong(f[4]) / 1000000;
                String name = "◢ " + f[5] + "  [" + (tcp ? "TCP" : "UDP") + "]\n" + f[1]
                        + "\n⚡ " + mbps + " Mbps   ◷ " + f[3] + " ms   👤 " + f[7];
                list.addView(button(name, tcp ? CYAN : 0xFFB9A7FF, v -> { stopAuto(null); servers.dismiss(); power.set(1, "توقف"); connect(cfg); }));
            } catch (Exception ignored) {}
        }
        configs.addAll(udp);
    }

    void connect(String cfg) {
        pending = cfg;
        Intent i = VpnService.prepare(this);
        if (i != null) startActivityForResult(i, 1);
        else start();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == 1 && res == RESULT_OK) start();
    }

    void start() {
        if (pending == null) return;
        try {
            ConfigParser parser = new ConfigParser();
            parser.parseConfig(new StringReader(pending
                    + "\ndata-ciphers AES-256-GCM:AES-128-GCM:CHACHA20-POLY1305:AES-128-CBC\ntls-cert-profile insecure\n"));
            VpnProfile p = parser.convertProfile();
            p.mName = "VPN Gate";
            p.mUsername = "vpn";
            p.mPassword = "vpn";
            p.mAllowedAppsVpn = new HashSet<>(prefs.getStringSet("bypass", new HashSet<>()));
            p.mAllowedAppsVpnAreDisallowed = true;
            ProfileManager.setTemporaryProfile(this, p);
            VPNLaunchHelper.startOpenVpn(p, getBaseContext(), "vpngate", true);
            timer.removeCallbacksAndMessages(null);
            if (auto) timer.postDelayed(tryNext, 15000);
        } catch (Exception e) {
            status.setText("خطا: " + e.getMessage());
        }
    }

    @Override public void updateState(String state, String msg, int res, ConnectionStatus level, Intent i) {
        runOnUiThread(() -> {
            if (level == ConnectionStatus.LEVEL_CONNECTED) {
                stopAuto("متصل شد ✓");
                power.set(2, "قطع اتصال");
                return;
            }
            if (level == ConnectionStatus.LEVEL_NOTCONNECTED || level == ConnectionStatus.LEVEL_AUTH_FAILED) {
                if (!auto) power.set(0, "اتصال خودکار");
            } else power.set(1, "توقف");
            status.setText((auto ? "سرور " + next + " • " : "وضعیت: ") + state);
        });
    }

    @Override public void setConnectedVPN(String uuid) {}
}
