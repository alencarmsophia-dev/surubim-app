package app.surubim.player;

import android.app.Activity;
import android.content.Intent;

import java.util.List;

/**
 * Delegador leve que direciona qualquer abertura da Central de Esportes
 * diretamente para a tela nativa Edge-to-Edge SportsHubActivity.
 */
public class SportsHubHelper {

    public interface ChannelActionListener {
        void onOpenSportsChannels(List<String> filterKeywords, String toastMsg);
    }

    private static ChannelActionListener pendingListener;

    static void dispatchOpenSportsChannels(List<String> filterKeywords, String toastMsg) {
        ChannelActionListener l = pendingListener;
        if (l != null) {
            l.onOpenSportsChannels(filterKeywords, toastMsg);
        }
    }

    public static void open(final Activity act, final int initialTab, final ChannelActionListener listener) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        if (ProfileManager.isKidsMode(act)) return;
        pendingListener = listener;
        Intent i = new Intent(act, SportsHubActivity.class);
        i.putExtra("initial_tab", initialTab);
        act.startActivity(i);
        act.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }
}
