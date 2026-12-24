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

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("vpngate", 0);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(1);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(32, in.getSystemWindowInsetTop() + 24, 32, in.getSystemWindowInsetBottom() + 16);
            return in;
        });
        TextView title = label("// CYBER_GATE", 28, CYAN);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        root.addView(title);
        status = label("آماده", 14, PINK);
        root.addView(status);
        root.addView(button("قطع اتصال", PINK, v -> startActivity(new Intent(this, DisconnectVPN.class))));
        root.addView(button("به‌روزرسانی سرورها", CYAN, v -> load()));
        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(1);
        sv.addView(list);
        root.addView(sv);
        setContentView(root);
        VpnStatus.addStateListener(this);
        show(prefs.getString("csv", ""));
        load();
    }

    @Override protected void onDestroy() {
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
        for (String line : csv.split("\r?\n")) {
            String[] f = line.split(",");
            if (line.startsWith("*") || line.startsWith("#") || f.length < 15) continue;
            try {
                String cfg = new String(Base64.decode(f[f.length - 1].trim(), Base64.DEFAULT), "UTF-8");
                boolean tcp = cfg.contains("\nproto tcp");
                String name = f[5] + "  " + (tcp ? "TCP" : "UDP") + "  •  " + f[1];
                list.addView(button(name, tcp ? CYAN : 0xFFB9A7FF, v -> connect(cfg)));
            } catch (Exception ignored) {}
        }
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
            ProfileManager.setTemporaryProfile(this, p);
            VPNLaunchHelper.startOpenVpn(p, getBaseContext(), "vpngate", true);
        } catch (Exception e) {
            status.setText("خطا: " + e.getMessage());
        }
    }

    @Override public void updateState(String state, String msg, int res, ConnectionStatus level, Intent i) {
        runOnUiThread(() -> status.setText(level == ConnectionStatus.LEVEL_CONNECTED ? "متصل شد ✓" : "وضعیت: " + state));
    }

    @Override public void setConnectedVPN(String uuid) {}
}
