package app.surubim.player;

import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

/**
 * Tela de preparação cinematográfica pós-login: baixa e indexa todo o catálogo
 * em 1 única passada enquanto exibe mensagens elegantes de preparação do perfil.
 */
public class SetupActivity extends AppCompatActivity {
    private static final String[] PHRASES = {
            "Configurando seu perfil...",
            "Organizando filmes e lançamentos...",
            "Preparando suas séries e temporadas...",
            "Ajustando canais ao vivo...",
            "Personalizando sua experiência..."
    };

    private TextView tvPhrase, tvPct, tvSub;
    private ProgressBar pb;
    private Button btnRetry;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int phraseIdx = 0;
    private boolean running = true;

    private final Runnable rotatePhrase = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            phraseIdx = (phraseIdx + 1) % PHRASES.length;
            tvPhrase.animate().alpha(0f).setDuration(220).withEndAction(() -> {
                if (!running) return;
                tvPhrase.setText(PHRASES[phraseIdx]);
                tvPhrase.animate().alpha(1f).setDuration(260).start();
            }).start();
            handler.postDelayed(this, 2400);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        startUniversalSync();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        running = false;
        handler.removeCallbacksAndMessages(null);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#07090E"));
        root.setPadding(dp(36), dp(36), dp(36), dp(36));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_brand_mark);
        root.addView(logo, new LinearLayout.LayoutParams(dp(58), dp(58)));

        TextView brand = new TextView(this);
        brand.setText("SURUBIM");
        brand.setTextColor(Color.parseColor("#F5F7FA"));
        brand.setTextSize(22);
        brand.setLetterSpacing(0.28f);
        brand.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        brand.setPadding(0, dp(14), 0, dp(24));
        root.addView(brand);

        tvPhrase = new TextView(this);
        tvPhrase.setText(PHRASES[0]);
        tvPhrase.setTextColor(Color.parseColor("#DCE2EE"));
        tvPhrase.setTextSize(16);
        tvPhrase.setGravity(Gravity.CENTER);
        root.addView(tvPhrase);

        pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(6);
        pb.getProgressDrawable().setColorFilter(Color.parseColor("#D9A441"), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(240), dp(6));
        plp.topMargin = dp(20);
        root.addView(pb, plp);

        tvPct = new TextView(this);
        tvPct.setText("6%");
        tvPct.setTextColor(Color.parseColor("#D9A441"));
        tvPct.setTextSize(12);
        tvPct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvPct.setPadding(0, dp(10), 0, 0);
        root.addView(tvPct);

        tvSub = new TextView(this);
        tvSub.setText("Isso acontece apenas uma vez para deixar tudo instantâneo.");
        tvSub.setTextColor(Color.parseColor("#6D778B"));
        tvSub.setTextSize(12);
        tvSub.setGravity(Gravity.CENTER);
        tvSub.setPadding(0, dp(16), 0, 0);
        root.addView(tvSub);

        btnRetry = new Button(this);
        btnRetry.setText("Tentar novamente");
        btnRetry.setAllCaps(false);
        btnRetry.setTextColor(Color.parseColor("#14110A"));
        btnRetry.setTypeface(Typeface.DEFAULT_BOLD);
        btnRetry.setBackgroundResource(R.drawable.bg_gold_pill);
        btnRetry.setPadding(dp(24), 0, dp(24), 0);
        btnRetry.setVisibility(View.GONE);
        btnRetry.setOnClickListener(v -> startUniversalSync());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        rlp.topMargin = dp(20);
        root.addView(btnRetry, rlp);

        setContentView(root);
    }

    private void startUniversalSync() {
        btnRetry.setVisibility(View.GONE);
        tvSub.setText("Isso acontece apenas uma vez para deixar tudo instantâneo.");
        pb.setProgress(6);
        tvPct.setText("6%");
        handler.removeCallbacks(rotatePhrase);
        handler.postDelayed(rotatePhrase, 2200);

        final SharedPreferences sp = ApiClient.prefs(this);
        final String tok = sp.getString("token", "");
        if (tok.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        new Thread(() -> {
            try {
                ApiClient.ApiResult res = ApiClient.getSignedUrls(this, tok);
                if (res.code == 401 || res.code == 403) {
                    runOnUiThread(() -> {
                        sp.edit().remove("token").apply();
                        Intent i = new Intent(this, LoginActivity.class);
                        i.putExtra("force_login", true);
                        startActivity(i);
                        finish();
                    });
                    return;
                }
                if (res.code != 200 || res.json == null) {
                    throw new Exception(res.error != null ? res.error : "Sem resposta do servidor");
                }
                JSONObject cat = res.json.getJSONObject("catalog");
                CatalogDb.get(this).importAllAtOnce(cat.getString("url"), cat.optLong("size", 0), (cnt, pct) -> runOnUiThread(() -> {
                    int p = Math.max(6, pct);
                    pb.setProgress(p);
                    tvPct.setText(p + "%");
                }));
                sp.edit()
                        .putBoolean("catalog_ready", true)
                        .putBoolean("loaded_0", true)
                        .putBoolean("loaded_1", true)
                        .putBoolean("loaded_2", true)
                        .putInt("version", res.json.optInt("version", sp.getInt("version", 1)))
                        .apply();
                runOnUiThread(() -> {
                    running = false;
                    handler.removeCallbacksAndMessages(null);
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    handler.removeCallbacks(rotatePhrase);
                    tvPhrase.setText("Não foi possível preparar seu perfil");
                    tvSub.setText(e.getMessage() != null ? e.getMessage() : "Verifique sua conexão e tente novamente.");
                    btnRetry.setVisibility(View.VISIBLE);
                });
            }
        }).start();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
