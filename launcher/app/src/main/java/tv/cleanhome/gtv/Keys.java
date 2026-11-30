package tv.cleanhome.gtv;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The remote's Netflix, YouTube and Prime Video buttons, from inside any app. TCL's Google TV firmware hands
 * them to launcherx (disabled by kit/home.txt). The press still shows in the log: on G03 (Android 11) as a
 * ContextImpl warning naming TclPhoneWindowManager.startNetflix / startYouTube / startPrimeVideo, on G10
 * (Android 12) as WindowManager's handleKeyBeforeQueueing line with the key code. This reads the log
 * (READ_LOGS, granted by setup.sh) and opens the app.
 *
 * It's an accessibility service only so Android keeps it running and binds it again after a reboot; it asks
 * for no key filtering, since any key-filtering service stops held volume from repeating on TCL firmware.
 */
public class Keys extends AccessibilityService {
    static final Pattern PRESS = Pattern.compile("TclPhoneWindowManager\\.start(Netflix|YouTube|PrimeVideo):"
            + "|handleKeyBeforeQueueing.*action=ACTION_DOWN, keyCode=(4062|4065|4099),.*repeatCount=0,");
    // The TV starting to turn off (power button, or Google Home's CEC standby). Going to sleep ends the
    // screensaver, and the app under it comes back; Prime Video then turns the screen on again. Home first.
    static final Pattern SLEEP = Pattern.compile("sendBroadcastVoiceStanby start|Going to sleep due to");
    volatile Process logcat;
    volatile boolean running;

    @Override protected void onServiceConnected() {
        running = true;
        Thread t = new Thread(this::read, "keys");
        t.setDaemon(true);
        t.start();
    }

    // ponytail: TCL debug output, not an API; a firmware update that drops the warning silently stops this.
    void read() {
        while (running) {
            try {
                // -T from now: a restarted reader doesn't replay old presses.
                String now = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
                logcat = new ProcessBuilder("logcat", "-v", "brief", "-T", now, "-s", "ContextImpl:W", "WindowManager:D",
                        "TclPowerManagerService:D", "PowerManagerService:I")
                        .redirectErrorStream(true).start();
                BufferedReader in = new BufferedReader(new InputStreamReader(logcat.getInputStream()));
                for (String line; (line = in.readLine()) != null; ) {
                    Matcher m = PRESS.matcher(line);
                    if (m.find()) open(m.group(1) != null ? m.group(1) : m.group(2));
                    else if (SLEEP.matcher(line).find()) home();
                }
            } catch (Exception ignored) { }
            if (logcat != null) logcat.destroy();
            try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
        }
    }

    void open(String button) {
        String pkg = button.equals("Netflix") || button.equals("4062") ? "com.netflix.ninja"
                : button.equals("YouTube") || button.equals("4065") ? "com.google.android.youtube.tv"
                : "com.amazon.amazonvideo.livingroom";
        Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }

    void home() {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }

    @Override public void onDestroy() {
        running = false;
        if (logcat != null) logcat.destroy();
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
}
