package app.surubim.player;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import android.net.Uri;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class SettingsActivity extends AppCompatActivity {
    private static final String[] ASPECT_LABELS = {"Ajustar", "Preencher", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido", "Equilibrado", "Alto"};

    private TextView tvAccInfo, valAspect, valBuffer, valAutoNext, valHideAdult, valPin, valUpdate;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        refreshUi();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#07090E"));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(14), dp(16), dp(12));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_card);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        top.addView(btnBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView ttl = new TextView(this);
        ttl.setText("Perfil e Configurações");
        ttl.setTextColor(Color.WHITE);
        ttl.setTextSize(19);
        ttl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        ttl.setPadding(dp(14), 0, 0, 0);
        top.addView(ttl);
        root.addView(top);

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(6), dp(18), dp(30));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout accCard = new LinearLayout(this);
        accCard.setOrientation(LinearLayout.VERTICAL);
        accCard.setBackgroundResource(R.drawable.bg_card);
        accCard.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView k = new TextView(this);
        k.setText("SUA CONTA");
        k.setTextColor(Color.parseColor("#D9A441"));
        k.setTextSize(11);
        k.setLetterSpacing(0.16f);
        k.setTypeface(Typeface.DEFAULT_BOLD);
        accCard.addView(k);
        tvAccInfo = new TextView(this);
        tvAccInfo.setTextColor(Color.parseColor("#DCE2EE"));
        tvAccInfo.setTextSize(14);
        tvAccInfo.setLineSpacing(dp(4), 1f);
        tvAccInfo.setPadding(0, dp(8), 0, 0);
        accCard.addView(tvAccInfo);
        col.addView(accCard);

        col.addView(makeSec("CONECTAR SMART TV"));
        addRow(col, "Ativar minha TV", "Digite o código de 6 dígitos da Fire TV ou TV LG", v -> showActivateTvDialog()).setText("Ativar");

        col.addView(makeSec("ATUALIZAÇÃO DO APLICATIVO"));
        valUpdate = addRow(col, "Atualizar aplicativo", "Verifica se há uma nova versão do Surubim", v -> checkAppUpdateNow());
        valUpdate.setText("Verificar");

        col.addView(makeSec("REPRODUTOR DE VÍDEO"));
        valAspect = addRow(col, "Proporção padrão da tela", "Formato inicial do vídeo", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_aspect", (sp.getInt("pref_aspect", 0) + 1) % 3).apply();
            refreshUi();
        });
        valBuffer = addRow(col, "Perfil de buffer", "Ajuste para 4G ou Wi-Fi", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_buffer", (sp.getInt("pref_buffer", 0) + 1) % 3).apply();
            refreshUi();
        });
        valAutoNext = addRow(col, "Próximo episódio automático", "Avança ao terminar o episódio", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putBoolean("pref_auto_next", !sp.getBoolean("pref_auto_next", true)).apply();
            refreshUi();
        });

        col.addView(makeSec("CONTROLE PARENTAL"));
        valHideAdult = addRow(col, "Ocultar categorias adultas (+18)", "Protegido por PIN de 4 dígitos", v -> handleToggleAdult());
        valPin = addRow(col, "PIN do Controle Parental", "Definir ou remover senha", v -> handleManagePin());

        col.addView(makeSec("CATÁLOGO E ARMAZENAMENTO"));
        addRow(col, "Atualizar catálogo agora", "Baixa e organiza novamente todo o conteúdo", v -> {
            ApiClient.prefs(this).edit().putBoolean("catalog_ready", false).apply();
            Intent i = new Intent(this, SetupActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            finish();
        }).setText("Atualizar");

        addRow(col, "Limpar cache de capas", "Libera espaço em disco no celular", v -> {
            new Thread(() -> {
                for (String sub : new String[]{"posters_hd", "posters", "img_cache"}) {
                    File dir = new File(getCacheDir(), sub);
                    if (dir.exists() && dir.isDirectory()) {
                        File[] fs = dir.listFiles();
                        if (fs != null) for (File f : fs) f.delete();
                    }
                }
            }).start();
            Toast.makeText(this, "Cache de capas limpo.", Toast.LENGTH_SHORT).show();
        }).setText("Limpar");

        TextView btnOut = new TextView(this);
        btnOut.setText("Sair da conta");
        btnOut.setGravity(Gravity.CENTER);
        btnOut.setTextColor(Color.parseColor("#E07A7A"));
        btnOut.setTextSize(15);
        btnOut.setTypeface(Typeface.DEFAULT_BOLD);
        btnOut.setBackgroundResource(R.drawable.bg_card);
        btnOut.setPadding(0, dp(14), 0, dp(14));
        btnOut.setOnClickListener(v -> confirmLogout());
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(20);
        col.addView(btnOut, olp);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private TextView makeSec(String t) {
        TextView tv = new TextView(this);
        tv.setText(t); tv.setTextColor(Color.parseColor("#D9A441")); tv.setTextSize(11);
        tv.setLetterSpacing(0.15f); tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(4), dp(18), 0, dp(8));
        return tv;
    }

    private TextView addRow(LinearLayout parent, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        row.setOnClickListener(click);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this); t1.setText(title); t1.setTextColor(Color.WHITE); t1.setTextSize(14);
        texts.addView(t1);
        TextView t2 = new TextView(this); t2.setText(sub); t2.setTextColor(Color.parseColor("#7D879A")); t2.setTextSize(12);
        texts.addView(t2);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = new TextView(this);
        val.setTextColor(Color.parseColor("#D9A441")); val.setTextSize(13); val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setPadding(dp(10), 0, 0, 0);
        row.addView(val);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(row, lp);
        return val;
    }

    private void refreshUi() {
        SharedPreferences sp = ApiClient.prefs(this);
        String name = sp.getString("user_note", "").trim();
        String exp = formatExpiry(sp.getString("expires_at", ""));
        String ver = "2.12";
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pi.versionName != null && !pi.versionName.isEmpty()) ver = pi.versionName;
        } catch (Exception ignored) {}
        tvAccInfo.setText("Usuário: " + sp.getString("username", "-")
                + (name.isEmpty() ? "" : ("\nNome: " + name))
                + "\nValidade: " + exp
                + "\nVersão: v" + ver);
        valAspect.setText(ASPECT_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_aspect", 0)))]);
        valBuffer.setText(BUFFER_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_buffer", 0)))]);
        valAutoNext.setText(sp.getBoolean("pref_auto_next", true) ? "Ativado" : "Desativado");
        valHideAdult.setText(sp.getBoolean("pref_hide_adult", false) ? "Ativado" : "Desativado");
        valPin.setText(sp.getString("pref_parental_pin", "").length() == 4 ? "Configurado" : "Não definido");
    }

    private void handleToggleAdult() {
        SharedPreferences sp = ApiClient.prefs(this);
        boolean cur = sp.getBoolean("pref_hide_adult", false);
        String pin = sp.getString("pref_parental_pin", "");
        if (!cur) {
            if (pin.length() != 4) promptSetPin("Criar PIN de 4 dígitos", () -> { sp.edit().putBoolean("pref_hide_adult", true).apply(); refreshUi(); });
            else { sp.edit().putBoolean("pref_hide_adult", true).apply(); refreshUi(); }
        } else {
            if (pin.length() == 4) promptVerifyPin("Desativar bloqueio +18", () -> { sp.edit().putBoolean("pref_hide_adult", false).apply(); refreshUi(); });
            else { sp.edit().putBoolean("pref_hide_adult", false).apply(); refreshUi(); }
        }
    }

    private void handleManagePin() {
        SharedPreferences sp = ApiClient.prefs(this);
        if (sp.getString("pref_parental_pin", "").length() != 4) promptSetPin("Definir PIN parental", this::refreshUi);
        else promptVerifyPin("Remover PIN parental", () -> { sp.edit().remove("pref_parental_pin").apply(); refreshUi(); Toast.makeText(this, "PIN removido.", Toast.LENGTH_SHORT).show(); });
    }

    private EditText makePinInput() {
        EditText et = new EditText(this);
        et.setHint("0000"); et.setTextColor(Color.WHITE); et.setTextSize(20);
        et.setGravity(Gravity.CENTER); et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        return et;
    }

    private void promptSetPin(String title, Runnable onDone) {
        final EditText et = makePinInput();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setMessage("Digite 4 números:").setView(et)
                .setPositiveButton("Salvar", (d, w) -> {
                    String val = et.getText().toString().trim();
                    if (val.length() != 4 || !val.matches("\\d{4}")) { Toast.makeText(this, "Digite exatamente 4 números.", Toast.LENGTH_SHORT).show(); return; }
                    ApiClient.prefs(this).edit().putString("pref_parental_pin", val).apply();
                    if (onDone != null) onDone.run();
                }).setNegativeButton("Cancelar", null).show();
    }

    private void promptVerifyPin(String title, Runnable onOk) {
        final EditText et = makePinInput();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setMessage("Digite seu PIN de 4 dígitos:").setView(et)
                .setPositiveButton("Confirmar", (d, w) -> {
                    if (et.getText().toString().trim().equals(ApiClient.prefs(this).getString("pref_parental_pin", ""))) { if (onOk != null) onOk.run(); }
                    else Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("Cancelar", null).show();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Sair da conta").setMessage("Deseja desconectar este aparelho?")
                .setPositiveButton("Sair", (d, w) -> {
                    ApiClient.prefs(this).edit().remove("token").putBoolean("catalog_ready", false).apply();
                    CatalogDb.get(this).clearAll();
                    Intent i = new Intent(this, LoginActivity.class);
                    i.putExtra("force_login", true);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(i);
                    finish();
                }).setNegativeButton("Cancelar", null).show();
    }

    private String formatExpiry(String iso) {
        if (iso == null || iso.trim().isEmpty() || "null".equals(iso)) return "Sem vencimento";
        if (iso.length() >= 10) {
            String[] p = iso.substring(0, 10).split("-");
            if (p.length == 3) return p[2] + "/" + p[1] + "/" + p[0];
        }
        return iso;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void checkAppUpdateNow() {
        valUpdate.setText("Verificando...");
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(ApiClient.SITE + "/app-version.json?t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(7000);
                c.setReadTimeout(7000);
                if (c.getResponseCode() != 200) throw new Exception("Servidor indisponível");
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line; while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONObject j = new JSONObject(sb.toString());
                int remoteCode = j.optInt("versionCode", 0);
                String remoteName = j.optString("versionName", "");
                String apkUrl = j.optString("apkUrl", ApiClient.SITE + "/Surubim.apk");
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                long localCode = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                String localName = pi.versionName;
                runOnUiThread(() -> {
                    valUpdate.setText("Verificar");
                    if (remoteCode > localCode && !apkUrl.isEmpty()) {
                        new AlertDialog.Builder(this)
                                .setTitle("Nova versão disponível")
                                .setMessage("A versão v" + remoteName + " (build " + remoteCode + ") está disponível.\n\nVocê está na v" + localName + ". Deseja baixar a atualização agora?")
                                .setPositiveButton("Baixar atualização", (d, w) ->
                                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))))
                                .setNegativeButton("Agora não", null)
                                .show();
                    } else {
                        Toast.makeText(this, "Você já está na versão mais recente (v" + localName + ")", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    valUpdate.setText("Verificar");
                    Toast.makeText(this, "Não foi possível verificar atualizações agora.", Toast.LENGTH_SHORT).show();
                });
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    private void showActivateTvDialog() {
        final EditText et = new EditText(this);
        et.setHint("000000");
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        et.setGravity(Gravity.CENTER);
        et.setTextSize(22);
        et.setLetterSpacing(0.25f);
        et.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        et.setPadding(dp(16), dp(14), dp(16), dp(14));

        new AlertDialog.Builder(this)
                .setTitle("Ativar minha TV")
                .setMessage("Informe o código de 6 dígitos exibido na tela da sua Fire TV ou TV LG:")
                .setView(et)
                .setPositiveButton("Ativar agora", (d, w) -> {
                    String code = et.getText().toString().replaceAll("\\D", "").trim();
                    if (code.length() != 6) {
                        Toast.makeText(this, "Digite os 6 números exibidos na TV.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    approveTvCodeAsync(code);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void approveTvCodeAsync(final String code) {
        final String tok = ApiClient.prefs(this).getString("token", "");
        if (tok.isEmpty()) {
            Toast.makeText(this, "Sessão expirada. Faça login novamente.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Ativando TV...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                JSONObject body = new JSONObject();
                body.put("action", "approve");
                body.put("code", code);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);

                c = (HttpURLConnection) new URL(ApiClient.SITE + "/api/qr").openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Authorization", "Bearer " + tok);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (OutputStream os = c.getOutputStream()) { os.write(bytes); }

                int status = c.getResponseCode();
                java.io.InputStream is = (status >= 200 && status < 300) ? c.getInputStream() : c.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line; while ((line = br.readLine()) != null) sb.append(line);
                    }
                }
                JSONObject res = sb.length() > 0 ? new JSONObject(sb.toString()) : new JSONObject();
                final boolean ok = (status == 200 && res.optBoolean("ok", false));
                final String msg = ok
                        ? "TV ativada! Ela já vai entrar automaticamente na sua conta."
                        : res.optString("error", "Código inválido ou expirado.");
                runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Erro de conexão ao ativar a TV.", Toast.LENGTH_LONG).show());
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }
}
