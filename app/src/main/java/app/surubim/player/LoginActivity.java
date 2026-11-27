package app.surubim.player;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URLDecoder;

public class LoginActivity extends AppCompatActivity {
    private EditText etUser, etPass;
    private Button btnEnter;
    private ProgressBar pb;
    private TextView tvErr;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String[] linkCreds = extractLinkCredentials(getIntent());
        boolean hasLinkCreds = (linkCreds != null && (!linkCreds[0].isEmpty() || !linkCreds[1].isEmpty()));

        SharedPreferences sp = ApiClient.prefs(this);
        if (!hasLinkCreds && !sp.getString("token", "").isEmpty() && !getIntent().getBooleanExtra("force_login", false)) {
            boolean ready = sp.getBoolean("catalog_ready", false);
            startActivity(new Intent(this, ready ? MainActivity.class : SetupActivity.class));
            finish();
            return;
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.parseColor("#080A0F"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(28), dp(48), dp(28), dp(36));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.logo_mark);
        brandRow.addView(mark, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView brand = new TextView(this);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.parseColor("#D9A441"));
        brand.setTextSize(15);
        brand.setLetterSpacing(0.24f);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setPadding(dp(10), 0, 0, 0);
        brandRow.addView(brand);
        root.addView(brandRow);

        TextView h1 = new TextView(this);
        h1.setText("Bem-vindo de volta");
        h1.setTextColor(Color.WHITE);
        h1.setTextSize(28);
        h1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h1.setPadding(0, dp(24), 0, dp(6));
        root.addView(h1);

        TextView sub = new TextView(this);
        sub.setText("Entre com o usuário e a senha do seu acesso.");
        sub.setTextColor(Color.parseColor("#7D879A"));
        sub.setTextSize(14);
        sub.setPadding(0, 0, 0, dp(26));
        root.addView(sub);

        root.addView(makeLabel("USUÁRIO"));
        etUser = makeInput("Digite seu usuário", false);
        etUser.setText(sp.getString("username", ""));
        root.addView(etUser);

        root.addView(makeLabel("SENHA"));
        etPass = makeInput("Digite sua senha", true);
        root.addView(etPass);

        btnEnter = new Button(this);
        btnEnter.setText("Entrar");
        btnEnter.setAllCaps(false);
        btnEnter.setTextColor(Color.parseColor("#14110A"));
        btnEnter.setTextSize(16);
        btnEnter.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnEnter.setBackgroundResource(R.drawable.bg_btn);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        blp.topMargin = dp(26);
        root.addView(btnEnter, blp);

        pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        plp.topMargin = dp(14);
        root.addView(pb, plp);

        tvErr = new TextView(this);
        tvErr.setTextColor(Color.parseColor("#E06C6C"));
        tvErr.setTextSize(14);
        tvErr.setPadding(0, dp(14), 0, 0);
        root.addView(tvErr);

        setContentView(scroll);
        btnEnter.setOnClickListener(v -> doLogin());

        if (hasLinkCreds) {
            applyLinkCredentials(linkCreds);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String[] creds = extractLinkCredentials(intent);
        if (creds != null && (!creds[0].isEmpty() || !creds[1].isEmpty())) {
            applyLinkCredentials(creds);
        }
    }

    private void applyLinkCredentials(String[] creds) {
        if (creds[0] != null && !creds[0].isEmpty()) etUser.setText(creds[0]);
        if (creds[1] != null && !creds[1].isEmpty()) etPass.setText(creds[1]);
        if (!etUser.getText().toString().trim().isEmpty() && !etPass.getText().toString().isEmpty()) {
            tvErr.setTextColor(Color.parseColor("#D9A441"));
            tvErr.setText("Acesso preenchido pelo link — entrando...");
            etUser.postDelayed(this::doLogin, 250);
        }
    }

    private static String[] extractLinkCredentials(Intent intent) {
        if (intent == null) return null;
        Uri data = intent.getData();
        if (data == null) return null;
        String u = "", p = "";
        try {
            String qu = data.getQueryParameter("u");
            String qp = data.getQueryParameter("p");
            if (qu != null) u = qu.trim();
            if (qp != null) p = qp.trim();
        } catch (Exception ignored) {}
        String frag = data.getEncodedFragment();
        if ((u.isEmpty() || p.isEmpty()) && frag != null && !frag.isEmpty()) {
            String cleanFrag = frag.startsWith("?") ? frag.substring(1) : frag;
            for (String pair : cleanFrag.split("&")) {
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String k = pair.substring(0, eq).trim();
                String v = pair.substring(eq + 1);
                try { v = URLDecoder.decode(v, "UTF-8"); } catch (Exception ignored) {}
                if ("u".equalsIgnoreCase(k) && u.isEmpty()) u = v.trim();
                else if ("p".equalsIgnoreCase(k) && p.isEmpty()) p = v.trim();
            }
        }
        if (u.isEmpty() && p.isEmpty()) return null;
        return new String[]{u, p};
    }

    private TextView makeLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#7D879A"));
        tv.setTextSize(11);
        tv.setLetterSpacing(0.14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, dp(14), 0, dp(6));
        return tv;
    }

    private EditText makeInput(String hint, boolean password) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#545D70"));
        et.setTextColor(Color.WHITE);
        et.setTextSize(16);
        et.setSingleLine(true);
        et.setPadding(dp(16), dp(14), dp(16), dp(14));
        et.setBackgroundResource(R.drawable.bg_card);
        et.setInputType(password
                ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        return et;
    }

    private void doLogin() {
        final String u = etUser.getText().toString().trim().toLowerCase();
        final String p = etPass.getText().toString();
        if (u.isEmpty() || p.isEmpty()) {
            tvErr.setText("Informe usuário e senha.");
            return;
        }
        btnEnter.setEnabled(false);
        pb.setVisibility(View.VISIBLE);
        tvErr.setText("");

        new Thread(() -> {
            ApiClient.ApiResult res = ApiClient.login(this, u, p);
            if (res.code != 200 || res.json == null) {
                runOnUiThread(() -> {
                    btnEnter.setEnabled(true);
                    pb.setVisibility(View.GONE);
                    tvErr.setTextColor(Color.parseColor("#E06C6C"));
                    tvErr.setText(res.error != null ? res.error : "Usuário ou senha inválidos.");
                });
                return;
            }
            try {
                JSONObject j = res.json;
                String token = j.getString("token");
                int ver = j.optInt("version", 1);
                String pkgName = j.optString("name", "Surubim");
                JSONObject uObj = j.optJSONObject("user");
                String uname = (uObj != null && !uObj.optString("username", "").isEmpty()) ? uObj.optString("username", "") : u;
                String note = uObj != null ? uObj.optString("note", "") : "";
                String exp = uObj != null ? uObj.optString("expires_at", "") : "";
                JSONArray tk = j.optJSONArray("tmdb_keys");
                JSONArray ok = j.optJSONArray("omdb_keys");

                CatalogDb.get(this).clearItemsOnly();
                ApiClient.prefs(this).edit()
                        .putString("token", token)
                        .putString("username", uname)
                        .putString("pkg_name", pkgName)
                        .putString("user_note", "null".equals(note) ? "" : note)
                        .putString("expires_at", "null".equals(exp) ? "" : exp)
                        .putString("tmdb_keys", tk != null ? tk.toString() : "")
                        .putString("omdb_keys", ok != null ? ok.toString() : "")
                        .putInt("version", ver)
                        .putBoolean("loaded_0", false)
                        .putBoolean("loaded_1", false)
                        .putBoolean("loaded_2", false)
                        .putBoolean("catalog_ready", false)
                        .apply();

                runOnUiThread(() -> {
                    boolean ready = ApiClient.prefs(this).getBoolean("catalog_ready", false);
            startActivity(new Intent(this, ready ? MainActivity.class : SetupActivity.class));
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnEnter.setEnabled(true);
                    pb.setVisibility(View.GONE);
                    tvErr.setText("Erro ao entrar: " + e.getMessage());
                });
            }
        }).start();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
