package com.RobinNotBad.BiliClient.uitest;

import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.widget.CompoundButton;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import com.RobinNotBad.BiliClient.R;
import com.RobinNotBad.BiliClient.activity.player.VodRouteQuality;
import com.RobinNotBad.BiliClient.activity.player.VodRoutingState;
import com.RobinNotBad.BiliClient.activity.settings.SettingGroupActivity;
import com.RobinNotBad.BiliClient.activity.settings.SettingMainActivity;
import com.RobinNotBad.BiliClient.activity.settings.SettingsIndex;
import com.RobinNotBad.BiliClient.adapter.SettingsAdapter;
import com.RobinNotBad.BiliClient.model.SettingSection;
import com.RobinNotBad.BiliClient.util.SettingsKeys;
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

/** 从真实设置搜索和开关走到播放器的降档提示判断，不访问视频接口。 */
public class ActualQualityNoticeDeviceTest {
    private static final String KEY = SettingsKeys.PLAYER_ACTUAL_QUALITY_NOTIFY_ENABLE;

    @Test public void searchOpensNoticeSwitchAndSuppressesOnlyQualityPrompt() {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        SharedPreferences prefs = SharedPreferencesUtil.getSharedPreferences();
        boolean hadKey = prefs.contains(KEY);
        boolean original = prefs.getBoolean(KEY, true);
        Instrumentation.ActivityMonitor monitor = inst.addMonitor(SettingGroupActivity.class.getName(), null, false);
        SettingGroupActivity target = null;
        try {
            assertTrue(prefs.edit().remove(KEY).commit());
            try (ActivityScenario<SettingMainActivity> scene = ActivityScenario.launch(SettingMainActivity.class)) {
                scene.onActivity(page -> {
                    SettingsIndex.Entry found = null;
                    for (SettingsIndex.Entry entry : SettingsIndex.INSTANCE.search(SettingsIndex.INSTANCE.build(), "请求画质")) {
                        if (!KEY.equals(entry.getHighlightId())) continue;
                        assertNull("不得出现重复搜索入口", found);
                        found = entry;
                    }
                    assertNotNull("搜索须能找到画质提示开关", found);
                    assertEquals("host.option.actual_quality_notify", found.getTargetId());
                    assertTrue(SettingsIndex.INSTANCE.openCurrent(page, found));
                });
                target = (SettingGroupActivity) inst.waitForMonitorWithTimeout(monitor, 5000);
                assertNotNull("实际搜索跳转未打开通知分组", target);
                SettingGroupActivity group = target;
                int[] pos = {-1};
                inst.runOnMainSync(() -> {
                    assertEquals("notify", group.getIntent().getStringExtra("group_type"));
                    assertEquals(KEY, group.getIntent().getStringExtra("highlight_id"));
                    RecyclerView rv = group.findViewById(R.id.recyclerView);
                    List<SettingSection> rows = ((SettingsAdapter) rv.getAdapter()).getList();
                    for (int i = 0; i < rows.size(); i++) {
                        SettingSection row = rows.get(i);
                        if (!KEY.equals(row.id)) continue;
                        assertEquals(-1, pos[0]);
                        pos[0] = i;
                        assertEquals("switch", row.type);
                        assertEquals("true", row.defaultValue);
                        assertEquals(group.getString(R.string.setting_player_actual_quality_notify), row.name);
                    }
                    assertTrue(pos[0] >= 0);
                    rv.scrollToPosition(pos[0]);
                });
                boolean[] clicked = {false};
                long deadline = SystemClock.elapsedRealtime() + 5000;
                while (!clicked[0] && SystemClock.elapsedRealtime() < deadline) {
                    inst.runOnMainSync(() -> {
                        RecyclerView rv = group.findViewById(R.id.recyclerView);
                        RecyclerView.ViewHolder holder = rv.findViewHolderForAdapterPosition(pos[0]);
                        if (holder == null) return;
                        CompoundButton button = holder.itemView.findViewById(R.id.setting_switch);
                        assertNotNull(button);
                        VodRoutingState routing = new VodRoutingState();
                        routing.setQuality(new VodRouteQuality(80, 64));
                        boolean oldPlayback = prefs.getBoolean(SettingsKeys.PLAYBACK_NOTIFICATION, true);
                        boolean oldAudio = prefs.getBoolean(SettingsKeys.AUDIO_NOTIFICATION, true);
                        boolean oldFailure = prefs.getBoolean(SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE, true);
                        assertTrue(button.isChecked());
                        assertTrue(routing.shouldNotifyFallback(1, 1, 64));
                        button.performClick();
                        assertFalse(button.isChecked());
                        assertFalse(prefs.getBoolean(KEY, true));
                        assertFalse(routing.shouldNotifyFallback(1, 2, 64));
                        button.performClick();
                        assertTrue(button.isChecked());
                        assertTrue(prefs.getBoolean(KEY, false));
                        assertFalse(routing.shouldNotifyFallback(1, 2, 64));
                        assertTrue(routing.shouldNotifyFallback(1, 3, 64));
                        assertEquals(new VodRouteQuality(80, 64), routing.getQuality());
                        assertEquals(oldPlayback, prefs.getBoolean(SettingsKeys.PLAYBACK_NOTIFICATION, true));
                        assertEquals(oldAudio, prefs.getBoolean(SettingsKeys.AUDIO_NOTIFICATION, true));
                        assertEquals(oldFailure, prefs.getBoolean(SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE, true));
                        clicked[0] = true;
                    });
                    if (!clicked[0]) SystemClock.sleep(40);
                }
                assertTrue("未找到真实通知开关", clicked[0]);
            }
        } finally {
            SettingGroupActivity group = target;
            if (group != null) inst.runOnMainSync(group::finish);
            inst.removeMonitor(monitor);
            SharedPreferences.Editor edit = prefs.edit();
            if (hadKey) edit.putBoolean(KEY, original); else edit.remove(KEY);
            assertTrue(edit.commit());
        }
    }
}
