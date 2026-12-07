package app.surubim.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Telas dedicadas e organizadas (v2.13):
 * - mode="account"  -> Minha Conta (avatar, status, tabela limpa de dados, atualizar app, ativar TV, sair)
 * - mode="settings" -> Configurações agrupadas em 3 cards limpos (Reprodutor, Controle Parental, Sistema)
 */
public class SettingsActivity extends AppCompatActivity {
    private static final String[] ASPECT_LABELS = {"Ajustar", "Preencher", "Zoom"};
    private static final String[] BUFFER_LABELS = {"Rápido", "Equilibrado", "Alto"};

    private String mode = "settings";
    private TextView valAspect, valBuffer, valAutoNext, valHideAdult, valPin, valUpdate;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String m = getIntent().getStringExtra("mode");
        if ("account".equals(m)) mode = "account";
        else mode = "settings";

        if ("account".equals(mode)) buildAccountUi();
        else buildSettingsUi();
    }

    private LinearLayout buildHeader(String titleText) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(16), dp(16), dp(12));

        ImageButton btnBack = new ImageButton(this);
        btnBack.setImageResource(R.drawable.ic_back);
        btnBack.setBackgroundResource(R.drawable.bg_glass_btn);
        btnBack.setScaleType(ImageView.ScaleType.CENTER);
        btnBack.setOnClickListener(v -> finish());
        top.addView(btnBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView ttl = new TextView(this);
        ttl.setText(titleText);
        ttl.setTextColor(Color.WHITE);
        ttl.setTextSize(20);
        ttl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        ttl.setPadding(dp(14), 0, 0, 0);
        top.addView(ttl);
        return top;
    }

    // ==================== TELA 1: MINHA CONTA ====================
    private void buildAccountUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#07090E"));
        root.addView(buildHeader("Minha Conta"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(8), dp(18), dp(32));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        SharedPreferences sp = ApiClient.prefs(this);
        String username = sp.getString("username", "-");
        String note = sp.getString("user_note", "").trim();
        String display = note.isEmpty() ? username : note;
        String initial = display.isEmpty() ? "S" : display.substring(0, 1).toUpperCase(Locale.ROOT);
        String exp = formatExpiry(sp.getString("expires_at", ""));
        String ver = getAppVersionName();
        String offlineUsed = DownloadManagerHelper.formatBytes(DownloadManagerHelper.get(this).getTotalStorageBytes());

        // Hero do perfil centralizado
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(0, dp(10), 0, dp(22));

        FrameLayout avatar = new FrameLayout(this);
        avatar.setBackgroundResource(R.drawable.bg_emblem_ring);
        TextView tvInit = new TextView(this);
        tvInit.setText(initial);
        tvInit.setTextColor(Color.parseColor("#D9A441"));
        tvInit.setTextSize(28);
        tvInit.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvInit.setGravity(Gravity.CENTER);
        avatar.addView(tvInit, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        hero.addView(avatar, new LinearLayout.LayoutParams(dp(76), dp(76)));

        TextView tvDisp = new TextView(this);
        tvDisp.setText(display);
        tvDisp.setTextColor(Color.WHITE);
        tvDisp.setTextSize(20);
        tvDisp.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tvDisp.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(12);
        hero.addView(tvDisp, dlp);

        TextView tvPill = new TextView(this);
        tvPill.setText("Acesso ativo");
        tvPill.setTextColor(Color.parseColor("#34D399"));
        tvPill.setTextSize(11.5f);
        tvPill.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Color.parseColor("#1A34D399"));
        pbg.setCornerRadius(dp(12));
        tvPill.setBackground(pbg);
        tvPill.setPadding(dp(12), dp(4), dp(12), dp(4));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(8);
        hero.addView(tvPill, plp);
        col.addView(hero);

        // Card agrupado: Detalhes da assinatura
        col.addView(makeSec("DADOS DA CONTA"));
        LinearLayout infoCard = makeGroupCard();
        addKvRow(infoCard, "Usuário", username);
        addGroupDivider(infoCard);
        addKvRow(infoCard, "Validade", exp);
        addGroupDivider(infoCard);
        addKvRow(infoCard, "Downloads offline", offlineUsed);
        addGroupDivider(infoCard);
        addKvRow(infoCard, "Versão do aplicativo", "v" + ver);
        col.addView(infoCard);

        // Card agrupado: Ações rápidas da conta
        col.addView(makeSec("ATALHOS"));
        LinearLayout actCard = makeGroupCard();
        addGroupRow(actCard, "Ativar minha TV", "Conectar Fire TV ou TV LG com código", "Ativar", v -> openActivateTvDialog(this));
        addGroupDivider(actCard);
        valUpdate = addGroupRow(actCard, "Atualizar aplicativo", "Verificar se há versão mais recente", "Verificar", v -> checkAppUpdateNow());
        addGroupDivider(actCard);
        addGroupRow(actCard, "Configurações do app", "Reprodutor, controle parental e cache", "Abrir", v -> {
            Intent i = new Intent(this, SettingsActivity.class);
            i.putExtra("mode", "settings");
            startActivity(i);
            finish();
        });
        col.addView(actCard);

        TextView btnOut = new TextView(this);
        btnOut.setText("Desconectar da conta");
        btnOut.setGravity(Gravity.CENTER);
        btnOut.setTextColor(Color.parseColor("#E07A7A"));
        btnOut.setTextSize(14.5f);
        btnOut.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnOut.setBackgroundResource(R.drawable.bg_card);
        btnOut.setPadding(0, dp(14), 0, dp(14));
        btnOut.setOnClickListener(v -> ProfileSheetHelper.confirmLogout(this));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(22);
        col.addView(btnOut, olp);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    // ==================== TELA 2: CONFIGURAÇÕES (AGRUPADAS E LIMPAS) ====================
    private void buildSettingsUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#07090E"));
        root.addView(buildHeader("Configurações"));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(4), dp(18), dp(32));
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Grupo 1: Reprodutor
        col.addView(makeSec("REPRODUTOR"));
        LinearLayout gPlayer = makeGroupCard();
        valAspect = addGroupRow(gPlayer, "Proporção da tela", "Formato padrão de exibição do vídeo", "", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_aspect", (sp.getInt("pref_aspect", 0) + 1) % 3).apply();
            refreshSettingsValues();
        });
        addGroupDivider(gPlayer);
        valBuffer = addGroupRow(gPlayer, "Perfil de conexão", "Ajuste de reserva para Wi-Fi ou 4G", "", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putInt("pref_buffer", (sp.getInt("pref_buffer", 0) + 1) % 3).apply();
            refreshSettingsValues();
        });
        addGroupDivider(gPlayer);
        valAutoNext = addGroupRow(gPlayer, "Próximo episódio automático", "Avança sozinho ao finalizar o episódio", "", v -> {
            SharedPreferences sp = ApiClient.prefs(this);
            sp.edit().putBoolean("pref_auto_next", !sp.getBoolean("pref_auto_next", true)).apply();
            refreshSettingsValues();
        });
        col.addView(gPlayer);

        // Grupo 2: Controle Parental
        col.addView(makeSec("CONTROLE PARENTAL"));
        LinearLayout gParent = makeGroupCard();
        valHideAdult = addGroupRow(gParent, "Ocultar categorias adultas (+18)", "Protegido por PIN de 4 dígitos", "", v -> handleToggleAdult());
        addGroupDivider(gParent);
        valPin = addGroupRow(gParent, "PIN de segurança", "Definir ou remover senha de 4 dígitos", "", v -> handleManagePin());
        col.addView(gParent);

        // Grupo 3: Sistema e Armazenamento
        col.addView(makeSec("SISTEMA E ARMAZENAMENTO"));
        LinearLayout gSys = makeGroupCard();
        valUpdate = addGroupRow(gSys, "Atualizar aplicativo", "Versão instalada v" + getAppVersionName(), "Verificar", v -> checkAppUpdateNow());
        addGroupDivider(gSys);
        addGroupRow(gSys, "Novidades da versão", "Veja o resumo das melhorias da v" + getAppVersionName(), "Abrir", v -> WhatsNewHelper.showNow(this));
        addGroupDivider(gSys);
        addGroupRow(gSys, "Sincronizar catálogo", "Atualiza a lista completa de filmes, séries e canais", "Atualizar", v -> {
            ApiClient.prefs(this).edit().putBoolean("catalog_ready", false).apply();
            Intent i = new Intent(this, SetupActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            finish();
        });
        addGroupDivider(gSys);
        addGroupRow(gSys, "Limpar cache de imagens", "Libera espaço temporário sem apagar downloads", "Limpar", v -> {
            new Thread(() -> {
                for (String sub : new String[]{"posters_hd", "posters", "img_cache"}) {
                    File dir = new File(getCacheDir(), sub);
                    if (dir.exists() && dir.isDirectory()) {
                        File[] fs = dir.listFiles();
                        if (fs != null) for (File f : fs) f.delete();
                    }
                }
            }).start();
            Toast.makeText(this, "Cache de imagens limpo.", Toast.LENGTH_SHORT).show();
        });
        col.addView(gSys);

        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        refreshSettingsValues();
    }

    private LinearLayout makeGroupCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(16), dp(2), dp(16), dp(2));
        return card;
    }

    private void addGroupDivider(LinearLayout card) {
        View d = new View(this);
        d.setBackgroundColor(Color.parseColor("#161E30"));
        card.addView(d, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
    }

    private void addKvRow(LinearLayout card, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(13), 0, dp(13));
        TextView t1 = new TextView(this);
        t1.setText(label);
        t1.setTextColor(Color.parseColor("#8A94A8"));
        t1.setTextSize(13.5f);
        row.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t2 = new TextView(this);
        t2.setText(value);
        t2.setTextColor(Color.WHITE);
        t2.setTextSize(14);
        t2.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        row.addView(t2);
        card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView addGroupRow(LinearLayout card, String title, String sub, String initialVal, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        row.setOnClickListener(click);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText(title);
        t1.setTextColor(Color.WHITE);
        t1.setTextSize(14.5f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(t1);
        TextView t2 = new TextView(this);
        t2.setText(sub);
        t2.setTextColor(Color.parseColor("#7D879C"));
        t2.setTextSize(11.5f);
        t2.setPadding(0, dp(2), 0, 0);
        texts.addView(t2);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setText(initialVal);
        val.setTextColor(Color.parseColor("#D9A441"));
        val.setTextSize(13);
        val.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        val.setPadding(dp(10), 0, 0, 0);
        row.addView(val);
        card.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return val;
    }

    private TextView makeSec(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextColor(Color.parseColor("#D9A441"));
        tv.setTextSize(10.5f);
        tv.setLetterSpacing(0.16f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(4), dp(18), 0, dp(8));
        return tv;
    }

    private void refreshSettingsValues() {
        if (valAspect == null) return;
        SharedPreferences sp = ApiClient.prefs(this);
        valAspect.setText(ASPECT_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_aspect", 0)))]);
        valBuffer.setText(BUFFER_LABELS[Math.max(0, Math.min(2, sp.getInt("pref_buffer", 0)))]);
        valAutoNext.setText(sp.getBoolean("pref_auto_next", true) ? "Ativado" : "Desativado");
        valHideAdult.setText(sp.getBoolean("hide_adult", true) ? "Ativado" : "Desativado");
        valPin.setText(sp.getString("pref_parental_pin", "").length() == 4 ? "Configurado" : "Não definido");
    }

    private String getAppVersionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (pi.versionName != null && !pi.versionName.isEmpty()) return pi.versionName;
        } catch (Exception ignored) {}
        return "2.13";
    }

    private void handleToggleAdult() {
        SharedPreferences sp = ApiClient.prefs(this);
        String pin = sp.getString("pref_parental_pin", "");
        boolean cur = sp.getBoolean("hide_adult", true);
        if (cur && pin.length() == 4) {
            promptPin("Digite o PIN de 4 dígitos para exibir categorias adultas", entered -> {
                if (pin.equals(entered)) {
                    sp.edit().putBoolean("hide_adult", false).apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "Categorias adultas liberadas.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            sp.edit().putBoolean("hide_adult", !cur).apply();
            refreshSettingsValues();
        }
    }

    private void handleManagePin() {
        SharedPreferences sp = ApiClient.prefs(this);
        String cur = sp.getString("pref_parental_pin", "");
        if (cur.length() == 4) {
            promptPin("Digite o PIN atual para remover", entered -> {
                if (cur.equals(entered)) {
                    sp.edit().remove("pref_parental_pin").apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "PIN removido.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "PIN incorreto.", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            promptPin("Crie um PIN de 4 dígitos", entered -> {
                if (entered != null && entered.matches("\\d{4}")) {
                    sp.edit().putString("pref_parental_pin", entered).putBoolean("hide_adult", true).apply();
                    refreshSettingsValues();
                    Toast.makeText(this, "PIN salvo com sucesso.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Informe exatamente 4 números.", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    private interface PinCallback { void onPin(String pin); }

    private void promptPin(String title, PinCallback cb) {
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        et.setGravity(Gravity.CENTER);
        et.setTextSize(20);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("Confirmar", (d, w) -> cb.onPin(et.getText().toString().trim()))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    public static void openActivateTvDialog(final Activity act) {
        final EditText et = new EditText(act);
        et.setHint("000000");
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        et.setGravity(Gravity.CENTER);
        et.setTextSize(22);
        et.setLetterSpacing(0.25f);
        et.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        int p = Math.round(16 * act.getResources().getDisplayMetrics().density);
        et.setPadding(p, p, p, p);

        new AlertDialog.Builder(act)
                .setTitle("Ativar minha TV")
                .setMessage("Digite o código de 6 dígitos exibido na sua Fire TV ou TV LG:")
                .setView(et)
                .setPositiveButton("Ativar agora", (d, w) -> {
                    String code = et.getText().toString().replaceAll("\\D", "").trim();
                    if (code.length() != 6) {
                        Toast.makeText(act, "Digite os 6 números exibidos na TV.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    approveTvCodeAsync(act, code);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private static void approveTvCodeAsync(final Activity act, final String code) {
        final String tok = ApiClient.prefs(act).getString("token", "");
        if (tok.isEmpty()) {
            Toast.makeText(act, "Sessão expirada. Faça login novamente.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(act, "Ativando TV...", Toast.LENGTH_SHORT).show();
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
                act.runOnUiThread(() -> Toast.makeText(act, msg, Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                act.runOnUiThread(() -> Toast.makeText(act, "Erro de conexão ao ativar a TV.", Toast.LENGTH_LONG).show());
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    private void checkAppUpdateNow() {
        if (valUpdate != null) valUpdate.setText("Verificando...");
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
                    if (valUpdate != null) valUpdate.setText("Verificar");
                    if (remoteCode > localCode && !apkUrl.isEmpty()) {
                        new AlertDialog.Builder(this)
                                .setTitle("Nova versão disponível")
                                .setMessage("A versão v" + remoteName + " está disponível.\n\nVocê está na v" + localName + ". Deseja baixar agora?")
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
                    if (valUpdate != null) valUpdate.setText("Verificar");
                    Toast.makeText(this, "Não foi possível verificar atualizações agora.", Toast.LENGTH_SHORT).show();
                });
            } finally {
                if (c != null) c.disconnect();
            }
        }).start();
    }

    public static String formatExpiry(String iso) {
        if (iso == null || iso.trim().isEmpty() || "null".equalsIgnoreCase(iso.trim())) return "Sem vencimento";
        try {
            if (iso.length() >= 10) {
                String[] p = iso.substring(0, 10).split("-");
                if (p.length == 3) return p[2] + "/" + p[1] + "/" + p[0];
            }
        } catch (Exception ignored) {}
        return iso;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
