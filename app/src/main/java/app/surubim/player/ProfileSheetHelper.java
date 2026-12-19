package app.surubim.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/**
 * Roteador nativo da Central de Conta e Configurações:
 * Abre SettingsActivity como tela Android nativa (sem camada de Dialog sobreposta),
 * com transição lateral suave e suporte total a Edge-to-Edge e gesto de voltar.
 */
public class ProfileSheetHelper {

    public static void show(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        Intent i = new Intent(act, SettingsActivity.class);
        i.putExtra("mode", "hub");
        act.startActivity(i);
        act.overridePendingTransition(R.anim.surubim_slide_in_right, R.anim.surubim_slide_out_left);
    }

    public static void confirmLogout(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        new AlertDialog.Builder(act)
                .setTitle("Desconectar da conta?")
                .setMessage("Você precisará informar usuário e senha para entrar novamente.")
                .setPositiveButton("Desconectar", (d, w) -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    final Context appCtx = act.getApplicationContext();
                    ApiClient.prefs(appCtx).edit()
                            .remove("token")
                            .putBoolean("catalog_ready", false)
                            .apply();
                    ProfileManager.clear(appCtx);
                    AppExecutors.io(() -> {
                        try {
                            CatalogDb.get(appCtx).clearAll();
                        } catch (Exception e) {
                            android.util.Log.w("SurubimApp", "logout clearAll err: " + e.getMessage());
                        }
                    });
                    Intent i = new Intent(act, LoginActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    act.startActivity(i);
                    act.finish();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    public static void confirmOpenAbout(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        new AlertDialog.Builder(act)
                .setTitle("Sobre o SURUBIM")
                .setMessage("Abrir a página oficial do SURUBIM no navegador para ver novidades e informações?")
                .setPositiveButton("Abrir site", (d, w) -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    try {
                        act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(ApiClient.SITE + "/sobre")));
                    } catch (Exception e) {
                        Toast.makeText(act, "Não foi possível abrir o navegador.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Agora não", null)
                .show();
    }
}
