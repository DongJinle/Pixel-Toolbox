package net.codex.nativeclone;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Transparent trampoline activity for desktop & dynamic shortcuts.
 * Launches the target app inside the Android CLONE profile with minimal latency
 * and finishes immediately without flashing the manager UI.
 */
public class ShortcutLaunchActivity extends Activity {
    private static final ExecutorService LAUNCH_EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        handleLaunch(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunch(intent);
    }

    private void handleLaunch(Intent intent) {
        final String pkg = intent != null ? intent.getStringExtra(CloneBackend.EXTRA_OPEN_CLONE) : null;
        final int cloneId = intent != null ? intent.getIntExtra(CloneBackend.EXTRA_CLONE_USER_ID, -1) : -1;

        if (!CloneBackend.validPackage(pkg)) {
            Toast.makeText(getApplicationContext(), "无效的快捷方式参数", Toast.LENGTH_SHORT).show();
            finishAndRemoveTask();
            return;
        }

        LAUNCH_EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    CloneBackend.launchClonedApp(getApplicationContext(), pkg, cloneId);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            finishAndRemoveTask();
                            overridePendingTransition(0, 0);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            String msg = e.getMessage();
                            if (msg == null || msg.isEmpty()) {
                                msg = "未知错误";
                            }
                            Toast.makeText(getApplicationContext(),
                                    "启动分身失败：" + msg, Toast.LENGTH_LONG).show();
                            finishAndRemoveTask();
                            overridePendingTransition(0, 0);
                        }
                    });
                }
            }
        });
    }
}
