package com.Sonic853.OpenGit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import com.Sonic853.OpenGit.activities.MainActivity;
import com.Sonic853.OpenGit.activities.PreferencesActivity;
import com.Sonic853.OpenGit.activities.PreferencesFragment;
import com.Sonic853.OpenGit.widgets.FlowLayout;
import com.Sonic853.OpenGit.widgets.PlotLaneView;
import java.util.concurrent.FutureTask;
import org.eclipse.jgit.internal.JGitText;
import org.eclipse.jgit.internal.transport.ssh.jsch.JSchText;
import org.junit.Test;
import static org.junit.Assert.*;

public class LocalizationTest {
    @Test
    public void installedPackageResolvesNamespacedScreensAndViews() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context app = instrumentation.getTargetContext();
        assertEquals("com.Sonic853.OpenGit.Lite", app.getPackageName());
        Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
        assertNotNull(launch);
        assertEquals(MainActivity.class.getName(), launch.getComponent().getClassName());

        Activity settings = instrumentation.startActivitySync(
                new Intent(app, PreferencesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            FutureTask<Void> inspect = new FutureTask<>(() -> {
                assertTrue(settings.getFragmentManager().findFragmentById(R.id.fragment_preferences) instanceof PreferencesFragment);
                View row = settings.getLayoutInflater().inflate(R.layout.item_commit, null);
                assertTrue(row.findViewById(R.id.plot_lane) instanceof PlotLaneView);
                assertTrue(row.findViewById(R.id.layout_ref) instanceof FlowLayout);
                return null;
            });
            instrumentation.runOnMainSync(inspect);
            inspect.get();
        } finally {
            instrumentation.runOnMainSync(settings::finish);
        }
    }

    @Test
    public void gitMessagesAndFormattedNamesUseChinese() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        FutureTask<Void> inspect = new FutureTask<>(() -> {
            // Use the app's JGit locale and the actual resource bundles loaded from the APK.
            assertEquals("正在接收对象", JGitText.get().receivingObjects);
            assertEquals("未通过身份验证", JGitText.get().notAuthorized);
            assertEquals("无法解析主机名", JSchText.get().unknownHost);
            Context app = instrumentation.getTargetContext();
            assertEquals("已克隆“仓库%2$s”", app.getString(R.string.clone_finished, "仓库%2$s"));
            return null;
        });
        instrumentation.runOnMainSync(inspect);
        inspect.get();
    }
}
