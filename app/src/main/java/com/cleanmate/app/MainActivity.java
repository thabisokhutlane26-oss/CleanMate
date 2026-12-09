package com.cleanmate.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.PendingIntent;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.InputType;
import android.util.Base64;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class MainActivity extends Activity {

    private static final int REQUEST_MEDIA = 100;
    private static final int REQUEST_DELETE = 200;
    private static final int REQUEST_USAGE = 300;
    private static final int REQUEST_UNINSTALL = 400;
    private static final String ACTION_UNINSTALL_RESULT = "com.cleanmate.app.UNINSTALL_RESULT";

    private static final long LARGE_FILE_SIZE = 50L * 1024L * 1024L;
    private static final long OLD_FILE_AGE = 365L * 24L * 60L * 60L;

    private static final int BG = Color.rgb(6, 14, 12);
    private static final int CARD = Color.rgb(15, 32, 27);
    private static final int CARD_ALT = Color.rgb(21, 45, 37);
    private static final int NEON = Color.rgb(0, 238, 118);
    private static final int NEON_GLOW = Color.rgb(12, 68, 42);
    private static final int WHITE = Color.rgb(242, 252, 247);
    private static final int MUTED = Color.rgb(142, 173, 159);
    private static final int BORDER = Color.rgb(34, 86, 65);
    private static final int DANGER = Color.rgb(255, 104, 104);

    private LinearLayout root;
    private LinearLayout page;
    private TextView scanSummary;
    private TextView dashboardStatus;
    private Button scanButton;

    private boolean scanCompleted = false;
    private boolean listMode = false;
    private boolean pinVerified = false;
    private boolean pinScreenVisible = false;
    private boolean returningFromExternalScreen = false;

    private String currentCategory = "HOME";
    private String currentScreen = "HOME";
    private String lastCleanedSummary = "1.8 GB freed up";

    private final List<FileInfo> allFiles = new ArrayList<>();
    private final List<FileInfo> visibleFiles = new ArrayList<>();
    private final List<AppInfo> installedApps = new ArrayList<>();
    private final List<String> uninstallQueue = new ArrayList<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private final LruCache<String, Bitmap> thumbCache = new LruCache<String, Bitmap>(64) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    private MediaPlayer mediaPlayer;
    private Button playingButton;
    private int uninstallIndex = 0;

    private EditText appSearch;
    private LinearLayout appListContainer;
    private String appSearchText = "";
    private boolean sortAppsBySize = true;

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setNavigationBarDividerColor(BORDER);
        }

        if (isPinEnabled()) {
            pinVerified = false;
            showPinGate();
        } else {
            pinVerified = true;
            showDashboard();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (!pinScreenVisible && !returningFromExternalScreen
                && isPinEnabled() && !pinVerified) {
            showPinGate();
        }

        returningFromExternalScreen = false;
    }

    private GradientDrawable panelBackground(int fill, int radius) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{
                        Color.argb(248, Color.red(fill), Color.green(fill), Color.blue(fill)),
                        Color.argb(232, 8, 30, 24)
                }
        );
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), BORDER);
        return d;
    }

    private GradientDrawable solidBackground(int fill, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), BORDER);
        return d;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(true);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private void gap(LinearLayout parent, int height) {
        parent.addView(new View(this), lp(1, dp(height)));
    }

    private void hgap(LinearLayout parent, int width) {
        parent.addView(new View(this), lp(dp(width), 1));
    }

    private LinearLayout card() {
        LinearLayout c = vertical();
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(panelBackground(CARD, 18));
        return c;
    }

    private Button button(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(primary ? Color.rgb(4, 28, 16) : WHITE);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setMinHeight(dp(42));
        b.setBackground(solidBackground(primary ? NEON : CARD_ALT, 14));
        return b;
    }

    private void setPage(boolean scrollable, boolean withBottomNav) {
        stopAudio();

        root = vertical();
        root.setBackgroundColor(BG);

        page = vertical();
        page.setPadding(dp(14), dp(8), dp(14), dp(12));

        if (scrollable) {
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            scroll.setClipToPadding(false);
            scroll.addView(page);
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            root.addView(page, new LinearLayout.LayoutParams(-1, 0, 1));
        }

        if (withBottomNav) {
            addBottomBar();
        }

        setContentView(root);
    }

    private void addTopHeader(String screenTitle, boolean isHome, Runnable onBack) {
        LinearLayout header = horizontal();

        if (isHome) {
            LinearLayout brand = vertical();
            LinearLayout topRow = horizontal();
            topRow.addView(new VectorIconView(this, "SHIELD", NEON), lp(dp(22), dp(22)));
            hgap(topRow, 6);
            topRow.addView(text("DroidTidy", 23, WHITE, true));
            brand.addView(topRow);
            brand.addView(text("CLEAN  •  SECURE  •  FAST", 8.5f, MUTED, true));
            header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));

            Button share = button("↗ Share", false);
            header.addView(share, lp(dp(76), dp(36)));
            hgap(header, 6);

            Button settingsBtn = button("⚙", false);
            header.addView(settingsBtn, lp(dp(38), dp(36)));

            share.setOnClickListener(v -> shareApp());
            settingsBtn.setOnClickListener(v -> showSettings());
        } else {
            Button back = button("‹ Back", false);
            header.addView(back, lp(dp(74), dp(36)));
            hgap(header, 10);
            header.addView(text(screenTitle, 19, WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
            back.setOnClickListener(v -> {
                if (onBack != null) {
                    onBack.run();
                } else {
                    showDashboard();
                }
            });
        }

        page.addView(header);
    }

    private void addBottomBar() {
        LinearLayout bar = horizontal();
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setBackground(solidBackground(CARD, 0));

        addNavTab(bar, "HOME", "Home", "HOME".equals(currentScreen), this::showDashboard);
        addNavTab(bar, "APPS", "Storage", "APPS".equals(currentScreen) || "FILES".equals(currentScreen), this::showAppStorage);
        addNavTab(bar, "BATTERY", "Battery", "BATTERY".equals(currentScreen), this::showBatteryScreen);
        addNavTab(bar, "SETTINGS", "Settings", "SETTINGS".equals(currentScreen), this::showSettings);

        root.addView(bar, lp(-1, dp(58)));
    }

    private void addNavTab(LinearLayout bar, String iconKey, String label, boolean active, Runnable action) {
        LinearLayout tab = vertical();
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(dp(4), dp(3), dp(4), dp(3));
        if (active) {
            tab.setBackground(solidBackground(NEON_GLOW, 10));
        }

        int color = active ? NEON : MUTED;
        tab.addView(new VectorIconView(this, iconKey, color), lp(dp(20), dp(20)));
        gap(tab, 2);
        TextView tv = text(label, 9.5f, color, active);
        tv.setGravity(Gravity.CENTER);
        tab.addView(tv);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        params.setMargins(dp(2), 0, dp(2), 0);
        bar.addView(tab, params);
        tab.setOnClickListener(v -> action.run());
    }

    // ==================== HOME SCREEN ====================

    private void showDashboard() {
        currentScreen = "HOME";
        setPage(true, true);
        addTopHeader("DroidTidy", true, null);

        gap(page, 10);

        long total = 0;
        long available = 0;
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            total = stat.getTotalBytes();
            available = stat.getAvailableBytes();
        } catch (Exception ignored) {
        }

        long used = Math.max(0, total - available);

        LinearLayout hero = card();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setBackground(panelBackground(NEON_GLOW, 20));

        hero.addView(text("Keep Your Phone Clean & Fast!", 15, WHITE, true));
        gap(hero, 10);

        StorageGaugeView gauge = new StorageGaugeView(
                this, used, total, NEON, CARD_ALT, WHITE, MUTED
        );
        hero.addView(gauge, lp(dp(136), dp(136)));
        gap(hero, 6);

        hero.addView(text(
                "Storage: " + formatSize(used) + " / " + formatSize(total)
                        + "  •  " + formatSize(available) + " free",
                11, MUTED, false
        ));
        gap(hero, 12);

        scanButton = button(
                scanCompleted ? "✦  Scan Again" : "✦  Clean Now",
                true
        );
        hero.addView(scanButton, lp(-1, dp(46)));
        scanButton.setOnClickListener(v -> startScan());
        page.addView(hero);

        gap(page, 8);

        LinearLayout statusBanner = horizontal();
        statusBanner.setPadding(dp(12), dp(8), dp(12), dp(8));
        statusBanner.setBackground(solidBackground(CARD, 12));
        statusBanner.addView(text("SCAN", 9, NEON, true));
        hgap(statusBanner, 8);
        scanSummary = text(
                scanCompleted
                        ? "Scan complete · " + allFiles.size() + " accessible media files"
                        : "Ready to scan photos, videos, audio & large files",
                10, WHITE, false
        );
        scanSummary.setMaxLines(1);
        scanSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusBanner.addView(scanSummary);
        page.addView(statusBanner);

        gap(page, 10);
        page.addView(text("POWER TOOLS", 10.5f, NEON, true));
        gap(page, 6);

        LinearLayout powerRow = horizontal();
        addPowerTile(powerRow, "STORAGE", "App Storage", this::showAppStorage);
        hgap(powerRow, 6);
        addPowerTile(powerRow, "LOCKER", "App Locker", this::showAppLocker);
        hgap(powerRow, 6);
        addPowerTile(powerRow, "BATTERY", "Battery", this::showBatteryScreen);
        page.addView(powerRow);

        gap(page, 10);

        LinearLayout toolHeader = horizontal();
        toolHeader.addView(
                text("MEDIA CLEANUP TOOLS", 10.5f, WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1)
        );
        Button modeBtn = button(listMode ? "Grid" : "List", false);
        modeBtn.setMinHeight(dp(30));
        toolHeader.addView(modeBtn, lp(dp(60), dp(30)));
        modeBtn.setOnClickListener(v -> {
            listMode = !listMode;
            showDashboard();
        });
        page.addView(toolHeader);
        gap(page, 6);

        addCleanupTools();

        gap(page, 10);
        dashboardStatus = text(
                "Your files stay yours. Review before deleting.",
                9.5f, MUTED, false
        );
        dashboardStatus.setGravity(Gravity.CENTER);
        page.addView(dashboardStatus);
    }

    private void addPowerTile(LinearLayout parent, String iconKey, String title, Runnable action) {
        LinearLayout tile = vertical();
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(6), dp(10), dp(6), dp(10));
        tile.setBackground(panelBackground(CARD, 15));

        tile.addView(new VectorIconView(this, iconKey, NEON), lp(dp(30), dp(30)));
        gap(tile, 5);
        TextView tv = text(title, 11, WHITE, true);
        tv.setGravity(Gravity.CENTER);
        tile.addView(tv);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(86), 1);
        parent.addView(tile, params);
        tile.setOnClickListener(v -> action.run());
    }

    private void addCleanupTools() {
        String[][] tools = {
                {"DUPLICATES", "Duplicates", "DUPLICATES"},
                {"SIMILAR", "Similar", "SIMILAR"},
                {"OLD", "Old photos", "OLD"},
                {"LARGE", "Large files", "LARGE"},
                {"SCREENSHOTS", "Screenshots", "SCREENSHOTS"},
                {"VIDEOS", "Videos", "VIDEOS"},
                {"AUDIO", "Audio", "AUDIO"},
                {"WHATSAPP_AUDIO", "WhatsApp audio", "WHATSAPP_AUDIO"},
                {"DOWNLOADS", "Downloads", "DOWNLOADS"}
        };

        if (listMode) {
            for (String[] item : tools) {
                LinearLayout row = horizontal();
                row.setPadding(dp(10), dp(8), dp(10), dp(8));
                row.setBackground(panelBackground(CARD, 12));
                row.addView(new VectorIconView(this, item[0], NEON), lp(dp(22), dp(22)));
                hgap(row, 10);
                row.addView(text(item[1], 11, WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
                row.addView(text("›", 18, MUTED, true));

                LinearLayout.LayoutParams rlp = lp(-1, dp(42));
                rlp.setMargins(0, dp(2), 0, dp(2));
                page.addView(row, rlp);
                row.setOnClickListener(v -> openCategory(item[2]));
            }
            return;
        }

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(3);
        grid.setUseDefaultMargins(false);

        for (String[] item : tools) {
            LinearLayout tile = vertical();
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(4), dp(6), dp(4), dp(6));
            tile.setBackground(panelBackground(CARD, 13));

            tile.addView(new VectorIconView(this, item[0], NEON), lp(dp(26), dp(26)));
            gap(tile, 4);
            TextView label = text(item[1], 9.5f, WHITE, true);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tile.addView(label);

            GridLayout.LayoutParams gp = new GridLayout.LayoutParams();
            gp.width = 0;
            gp.height = dp(66);
            gp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            gp.setMargins(dp(3), dp(3), dp(3), dp(3));
            grid.addView(tile, gp);
            tile.setOnClickListener(v -> openCategory(item[2]));
        }

        page.addView(grid);
    }

    // ==================== MEDIA SCAN & CATEGORY VIEW ====================

    private boolean granted(String permission) {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasMediaAccess() {
        if (Build.VERSION.SDK_INT < 33) {
            return granted(Manifest.permission.READ_EXTERNAL_STORAGE);
        }

        return granted(Manifest.permission.READ_MEDIA_IMAGES)
                || granted(Manifest.permission.READ_MEDIA_VIDEO)
                || granted(Manifest.permission.READ_MEDIA_AUDIO)
                || (Build.VERSION.SDK_INT >= 34
                && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED));
    }

    private void startScan() {
        if (!hasMediaAccess()) {
            if (Build.VERSION.SDK_INT >= 34) {
                requestPermissions(new String[]{
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_AUDIO,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                }, REQUEST_MEDIA);
            } else if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_AUDIO
                }, REQUEST_MEDIA);
            } else {
                requestPermissions(new String[]{
                        Manifest.permission.READ_EXTERNAL_STORAGE
                }, REQUEST_MEDIA);
            }
            return;
        }
        runScan();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);

        if (requestCode == REQUEST_MEDIA) {
            if (hasMediaAccess()) {
                runScan();
            } else {
                Toast.makeText(this, "Allow media access to scan your files.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void runScan() {
        if (scanButton != null) {
            scanButton.setEnabled(false);
            scanButton.setText("SCANNING…");
        }
        if (scanSummary != null) {
            scanSummary.setText("Scanning accessible media…");
        }

        executor.execute(() -> {
            List<FileInfo> found = new ArrayList<>();

            try {
                if (Build.VERSION.SDK_INT < 33) {
                    scanCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "IMAGE", found);
                    scanCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "VIDEO", found);
                    scanCollection(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "AUDIO", found);
                } else {
                    boolean selected = Build.VERSION.SDK_INT >= 34
                            && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);

                    if (granted(Manifest.permission.READ_MEDIA_IMAGES) || selected) {
                        scanCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "IMAGE", found);
                    }
                    if (granted(Manifest.permission.READ_MEDIA_VIDEO) || selected) {
                        scanCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "VIDEO", found);
                    }
                    if (granted(Manifest.permission.READ_MEDIA_AUDIO)) {
                        scanCollection(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "AUDIO", found);
                    }
                }

                allFiles.clear();
                allFiles.addAll(found);
                scanCompleted = true;

                handler.post(() -> {
                    showDashboard();
                    scanSummary.setText("Scan complete · " + allFiles.size() + " files found");
                    dashboardStatus.setText("Last scan: " + DateFormat.getDateTimeInstance().format(new Date()));
                    Toast.makeText(this, "Scan complete: " + allFiles.size() + " files", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                handler.post(() -> {
                    showDashboard();
                    Toast.makeText(this, "Scan failed. Check media permissions.", Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void scanCollection(Uri collection, String type, List<FileInfo> output) {
        String[] projection;
        if (Build.VERSION.SDK_INT >= 29) {
            projection = new String[]{
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.RELATIVE_PATH
            };
        } else {
            projection = new String[]{
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED
            };
        }

        try (Cursor c = getContentResolver().query(collection, projection, null, null, null)) {
            if (c == null) return;

            int idCol = c.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int dateCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int pathCol = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH);

            while (c.moveToNext()) {
                long id = idCol >= 0 ? c.getLong(idCol) : 0L;
                String name = nameCol >= 0 ? c.getString(nameCol) : "Unknown file";
                if (name == null) name = "Unknown file";
                long size = sizeCol >= 0 ? Math.max(0L, c.getLong(sizeCol)) : 0L;
                long date = dateCol >= 0 ? Math.max(0L, c.getLong(dateCol)) : 0L;
                String folder = pathCol >= 0 ? c.getString(pathCol) : "";

                Uri uri = Uri.withAppendedPath(collection, String.valueOf(id));
                output.add(new FileInfo(name, size, date, type, uri, folder));
            }
        }
    }

    private void openCategory(String category) {
        if (!scanCompleted) {
            Toast.makeText(this, "Run a scan first.", Toast.LENGTH_SHORT).show();
            return;
        }

        currentCategory = category;
        final List<FileInfo> snapshot = new ArrayList<>(allFiles);

        executor.execute(() -> {
            List<FileInfo> filtered = new ArrayList<>();
            long nowSeconds = System.currentTimeMillis() / 1000L;
            long oldLimit = nowSeconds - OLD_FILE_AGE;

            Map<Long, Integer> imageSizeCounts = new HashMap<>();
            if ("DUPLICATES".equals(category) || "SIMILAR".equals(category)) {
                for (FileInfo f : snapshot) {
                    if ("IMAGE".equals(f.type) && f.size > 0) {
                        Integer prev = imageSizeCounts.get(f.size);
                        imageSizeCounts.put(f.size, prev == null ? 1 : prev + 1);
                    }
                }
            }

            for (FileInfo f : snapshot) {
                f.selected = false;
                String folder = f.folder.toLowerCase(Locale.US);
                String name = f.name.toLowerCase(Locale.US);
                boolean include = false;

                switch (category) {
                    case "PHOTOS":
                        include = "IMAGE".equals(f.type);
                        break;
                    case "VIDEOS":
                        include = "VIDEO".equals(f.type);
                        break;
                    case "AUDIO":
                        include = "AUDIO".equals(f.type);
                        break;
                    case "WHATSAPP_AUDIO":
                        include = "AUDIO".equals(f.type)
                                && (folder.contains("whatsapp")
                                || name.contains("ptt")
                                || name.contains("whatsapp"));
                        break;
                    case "DOWNLOADS":
                        include = folder.contains("download");
                        break;
                    case "LARGE":
                        include = f.size >= LARGE_FILE_SIZE;
                        break;
                    case "OLD":
                        include = "IMAGE".equals(f.type)
                                && f.dateModified > 0L
                                && f.dateModified < oldLimit;
                        break;
                    case "SCREENSHOTS":
                        include = "IMAGE".equals(f.type)
                                && (name.contains("screenshot")
                                || name.contains("screen_shot")
                                || name.contains("screen-shot")
                                || folder.contains("screenshot"));
                        break;
                    case "DUPLICATES":
                    case "SIMILAR":
                        Integer count = imageSizeCounts.get(f.size);
                        include = "IMAGE".equals(f.type) && count != null && count > 1;
                        break;
                }

                if (include) {
                    filtered.add(f);
                }
            }

            Collections.sort(filtered, (a, b) -> Long.compare(b.size, a.size));

            handler.post(() -> {
                visibleFiles.clear();
                visibleFiles.addAll(filtered);
                showFileCategory(category);
            });
        });
    }

    private void showFileCategory(String category) {
        currentScreen = "FILES";
        setPage(true, true);
        addTopHeader(categoryTitle(category), false, this::showDashboard);

        gap(page, 8);

        long totalBytes = 0L;
        for (FileInfo f : visibleFiles) {
            totalBytes += Math.max(0L, f.size);
        }

        page.addView(text(
                visibleFiles.size() + " files (" + formatSize(totalBytes) + ") · review before deleting",
                11, MUTED, false
        ));
        gap(page, 10);

        LinearLayout actions = horizontal();
        Button select = button("Select all", false);
        Button delete = button("Delete selected", true);

        actions.addView(select, new LinearLayout.LayoutParams(0, dp(42), 1));
        hgap(actions, 8);
        actions.addView(delete, new LinearLayout.LayoutParams(0, dp(42), 1));
        page.addView(actions);

        select.setOnClickListener(v -> {
            boolean all = !visibleFiles.isEmpty();
            for (FileInfo f : visibleFiles) {
                if (!f.selected) {
                    all = false;
                    break;
                }
            }
            for (FileInfo f : visibleFiles) {
                f.selected = !all;
            }
            showFileCategory(category);
        });

        delete.setOnClickListener(v -> confirmDeleteSelected());
        gap(page, 10);

        if (visibleFiles.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("Nothing found here", 16, WHITE, true));
            gap(empty, 5);
            empty.addView(text(
                    "DUPLICATES".equals(category) || "SIMILAR".equals(category)
                            ? "No same-size image candidates were found. Same size does not prove identical content."
                            : "No matching accessible files were found.",
                    11.5f, MUTED, false
            ));
            page.addView(empty);
            return;
        }

        if ("DUPLICATES".equals(category) || "SIMILAR".equals(category)) {
            page.addView(text(
                    "Candidates are grouped by file size, not image content. Review each file before deleting.",
                    10, MUTED, false
            ));
            gap(page, 6);
        }

        int limit = Math.min(visibleFiles.size(), 100);
        for (int i = 0; i < limit; i++) {
            addFileRow(visibleFiles.get(i), i < 20);
        }

        if (visibleFiles.size() > limit) {
            gap(page, 6);
            page.addView(text(
                    "Showing top " + limit + " largest files out of " + visibleFiles.size() + ".",
                    10, MUTED, false
            ));
        }
    }

    private void addFileRow(FileInfo f, boolean loadThumbNow) {
        LinearLayout row = horizontal();
        row.setPadding(dp(8), dp(7), dp(8), dp(7));
        row.setBackground(panelBackground(CARD, 12));

        CheckBox check = new CheckBox(this);
        check.setButtonTintList(ColorStateList.valueOf(NEON));
        check.setChecked(f.selected);
        check.setOnCheckedChangeListener((b, checked) -> f.selected = checked);
        row.addView(check);

        if ("IMAGE".equals(f.type)) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackgroundColor(CARD_ALT);
            image.setImageResource(android.R.drawable.ic_menu_gallery);

            Bitmap cached = thumbCache.get(f.uri.toString());
            if (cached != null) {
                image.setImageBitmap(cached);
            } else if (loadThumbNow) {
                loadThumbnailAsync(f.uri, image);
            }

            LinearLayout.LayoutParams ilp = lp(dp(52), dp(52));
            ilp.setMargins(0, 0, dp(8), 0);
            row.addView(image, ilp);
            image.setOnClickListener(v -> openImage(f));
        }

        LinearLayout details = vertical();
        TextView name = text(f.name, 12, WHITE, true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.addView(name);
        details.addView(text(
                formatSize(f.size) + "  •  " + f.type,
                10, MUTED, false
        ));
        row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));

        if ("AUDIO".equals(f.type)) {
            Button play = button("▶", false);
            row.addView(play, lp(dp(48), dp(40)));
            play.setOnClickListener(v -> playAudio(f, play));
        }

        LinearLayout.LayoutParams rlp = lp(-1, -2);
        rlp.setMargins(0, dp(2), 0, dp(2));
        page.addView(row, rlp);
    }

    private void loadThumbnailAsync(Uri uri, ImageView target) {
        final String key = uri.toString();
        target.setTag(key);

        executor.execute(() -> {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is == null) return;
                    BitmapFactory.decodeStream(is, null, bounds);
                }

                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return;

                int sample = 1;
                while (bounds.outWidth / (sample * 2) >= 120
                        && bounds.outHeight / (sample * 2) >= 120) {
                    sample *= 2;
                }

                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                Bitmap decoded;
                try (InputStream is2 = getContentResolver().openInputStream(uri)) {
                    if (is2 == null) return;
                    decoded = BitmapFactory.decodeStream(is2, null, opts);
                }

                if (decoded != null) {
                    thumbCache.put(key, decoded);
                    handler.post(() -> {
                        if (key.equals(target.getTag())) {
                            target.setImageBitmap(decoded);
                        }
                    });
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void openImage(FileInfo f) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(f.uri, "image/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "No photo viewer is available.", Toast.LENGTH_SHORT).show();
        }
    }

    private void playAudio(FileInfo f, Button b) {
        try {
            if (mediaPlayer != null && playingButton == b) {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                    b.setText("▶");
                } else {
                    mediaPlayer.start();
                    b.setText("Ⅱ");
                }
                return;
            }

            stopAudio();
            mediaPlayer = MediaPlayer.create(this, f.uri);

            if (mediaPlayer == null) {
                Toast.makeText(this, "This audio format cannot be played.", Toast.LENGTH_SHORT).show();
                return;
            }

            playingButton = b;
            mediaPlayer.setOnCompletionListener(mp -> stopAudio());
            mediaPlayer.start();
            b.setText("Ⅱ");
        } catch (Exception e) {
            stopAudio();
            Toast.makeText(this, "Unable to play this audio file.", Toast.LENGTH_SHORT).show();
        }
    }

    private void stopAudio() {
        if (mediaPlayer != null) {
            try {
                mediaPlayer.stop();
            } catch (Exception ignored) {
            }
            mediaPlayer.release();
            mediaPlayer = null;
        }

        if (playingButton != null) {
            playingButton.setText("▶");
            playingButton = null;
        }
    }

    private void confirmDeleteSelected() {
        int count = 0;
        long bytes = 0L;
        for (FileInfo f : visibleFiles) {
            if (f.selected) {
                count++;
                bytes += Math.max(0L, f.size);
            }
        }

        if (count == 0) {
            Toast.makeText(this, "Select files first.", Toast.LENGTH_SHORT).show();
            return;
        }

        lastCleanedSummary = formatSize(bytes) + " (" + count + " files)";

        new AlertDialog.Builder(this)
                .setTitle("Review deletion")
                .setMessage("Ask Android to delete " + count + " selected file(s) ("
                        + formatSize(bytes) + ")? Android will show its own confirmation.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> deleteSelected())
                .show();
    }

    private void deleteSelected() {
        ArrayList<Uri> uris = new ArrayList<>();
        for (FileInfo f : visibleFiles) {
            if (f.selected) uris.add(f.uri);
        }

        if (uris.isEmpty()) {
            Toast.makeText(this, "Select files first.", Toast.LENGTH_SHORT).show();
            return;
        }

        if (Build.VERSION.SDK_INT >= 30) {
            try {
                PendingIntent request = MediaStore.createDeleteRequest(getContentResolver(), uris);
                returningFromExternalScreen = true;
                startIntentSenderForResult(request.getIntentSender(), REQUEST_DELETE, null, 0, 0, 0);
            } catch (Exception e) {
                Toast.makeText(this, "Could not open Android deletion confirmation.", Toast.LENGTH_LONG).show();
            }
        } else {
            Toast.makeText(this, "Safe multi-file deletion requires Android 11 or newer.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        returningFromExternalScreen = false;

        if (requestCode == REQUEST_DELETE) {
            if (resultCode == RESULT_OK) {
                scanCompleted = false;
                showCleanComplete(lastCleanedSummary);
            } else {
                Toast.makeText(this, "Deletion cancelled.", Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQUEST_USAGE) {
            showAppStorage();
        } else if (requestCode == REQUEST_UNINSTALL) {
            uninstallIndex++;
            launchNextUninstall();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && ACTION_UNINSTALL_RESULT.equals(intent.getAction())) {
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirmIntent != null) {
                    try {
                        returningFromExternalScreen = true;
                        startActivityForResult(confirmIntent, REQUEST_UNINSTALL);
                        return;
                    } catch (Exception ignored) {
                    }
                }
            }
            uninstallIndex++;
            launchNextUninstall();
        }
    }

    private void showCleanComplete(String freedSummary) {
        currentScreen = "CLEAN_COMPLETE";
        setPage(false, false);

        LinearLayout box = vertical();
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(24), dp(24), dp(24), dp(24));

        box.addView(new VectorIconView(this, "CHECK_CIRCLE", NEON), lp(dp(96), dp(96)));
        gap(box, 16);

        TextView title = text("Clean Complete!", 24, WHITE, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        gap(box, 6);

        TextView sub = text(freedSummary + " freed up", 14, NEON, true);
        sub.setGravity(Gravity.CENTER);
        box.addView(sub);
        gap(box, 24);

        Button done = button("Great!", true);
        box.addView(done, lp(-1, dp(48)));
        done.setOnClickListener(v -> showDashboard());

        page.addView(box, new LinearLayout.LayoutParams(-1, -1));
    }

    private String categoryTitle(String category) {
        switch (category) {
            case "DUPLICATES": return "Duplicate candidates";
            case "SIMILAR": return "Similar photos";
            case "OLD": return "Old photos";
            case "LARGE": return "Large files";
            case "SCREENSHOTS": return "Screenshots";
            case "VIDEOS": return "Videos";
            case "AUDIO": return "Audio files";
            case "WHATSAPP_AUDIO": return "WhatsApp audio";
            case "DOWNLOADS": return "Downloads";
            case "PHOTOS": return "All photos";
            default: return "Files";
        }
    }

    // ==================== APP STORAGE MANAGER ====================

    private boolean hasUsageAccess() {
        try {
            AppOpsManager appOps = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = appOps.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(),
                    getPackageName()
            );
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    private void requestUsageAccess() {
        try {
            returningFromExternalScreen = true;
            startActivityForResult(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), REQUEST_USAGE);
        } catch (Exception e) {
            Toast.makeText(this, "Open Settings > Special app access > Usage access.", Toast.LENGTH_LONG).show();
        }
    }

    private void showAppStorage() {
        currentScreen = "APPS";
        setPage(true, true);
        addTopHeader("App Storage", false, this::showDashboard);

        gap(page, 10);

        if (!hasUsageAccess()) {
            LinearLayout access = card();
            access.addView(text("Enable Usage Access", 14, NEON, true));
            gap(access, 4);
            access.addView(text(
                    "Grant Usage Access so Android can report app storage sizes and recent usage history.",
                    11, MUTED, false
            ));
            gap(access, 8);
            Button grant = button("Open Usage Access Settings", true);
            access.addView(grant);
            grant.setOnClickListener(v -> requestUsageAccess());
            page.addView(access);
            gap(page, 10);
        }

        appSearch = new EditText(this);
        appSearch.setSingleLine(true);
        appSearch.setTextSize(12);
        appSearch.setHint("Search installed apps…");
        appSearch.setHintTextColor(MUTED);
        appSearch.setTextColor(WHITE);
        appSearch.setPadding(dp(12), 0, dp(12), 0);
        appSearch.setBackground(solidBackground(CARD_ALT, 12));
        page.addView(appSearch, lp(-1, dp(44)));

        appSearch.setText(appSearchText);
        appSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                appSearchText = s.toString();
                renderAppRows();
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });

        gap(page, 8);

        LinearLayout summary = horizontal();
        summary.addView(
                text(installedApps.size() + " apps loaded", 11, WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1)
        );
        Button refresh = button("↻ Refresh", false);
        refresh.setMinHeight(dp(34));
        summary.addView(refresh);
        refresh.setOnClickListener(v -> loadInstalledApps());
        page.addView(summary);

        gap(page, 8);

        LinearLayout controls = horizontal();
        Button selectAll = button("Select all", false);
        Button uninstall = button("Uninstall selected", true);
        controls.addView(selectAll, new LinearLayout.LayoutParams(0, dp(42), 1));
        hgap(controls, 6);
        controls.addView(uninstall, new LinearLayout.LayoutParams(0, dp(42), 1));
        page.addView(controls);

        selectAll.setOnClickListener(v -> {
            boolean all = true;
            for (AppInfo a : installedApps) {
                if (matchesAppSearch(a) && !a.selected) {
                    all = false;
                    break;
                }
            }
            for (AppInfo a : installedApps) {
                if (matchesAppSearch(a)) a.selected = !all;
            }
            renderAppRows();
        });
        uninstall.setOnClickListener(v -> beginUninstall());

        gap(page, 8);

        LinearLayout sortRow = horizontal();
        sortRow.addView(text("SORT", 9, MUTED, true));
        hgap(sortRow, 8);
        Button bySize = button("Largest first", false);
        Button byName = button("Name A–Z", false);
        bySize.setMinHeight(dp(32));
        byName.setMinHeight(dp(32));
        sortRow.addView(bySize);
        hgap(sortRow, 6);
        sortRow.addView(byName);
        page.addView(sortRow);

        bySize.setOnClickListener(v -> {
            sortAppsBySize = true;
            Collections.sort(installedApps, (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes));
            renderAppRows();
        });
        byName.setOnClickListener(v -> {
            sortAppsBySize = false;
            Collections.sort(installedApps, (a, b) -> a.label.compareToIgnoreCase(b.label));
            renderAppRows();
        });

        gap(page, 6);
        appListContainer = vertical();
        page.addView(appListContainer);

        if (installedApps.isEmpty()) {
            appListContainer.addView(text("Loading installed apps…", 12, MUTED, false));
            loadInstalledApps();
        } else {
            renderAppRows();
        }
    }

    private boolean matchesAppSearch(AppInfo app) {
        String q = appSearchText == null ? "" : appSearchText.trim().toLowerCase(Locale.US);
        return q.isEmpty()
                || app.label.toLowerCase(Locale.US).contains(q)
                || app.packageName.toLowerCase(Locale.US).contains(q);
    }

    private void loadInstalledApps() {
        executor.execute(() -> {
            List<AppInfo> result = new ArrayList<>();
            Map<String, Long> lastUsed = getLastUsedMap();
            PackageManager pm = getPackageManager();

            try {
                List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
                for (ApplicationInfo ai : apps) {
                    if (ai.packageName.equals(getPackageName())) continue;
                    Intent launch = pm.getLaunchIntentForPackage(ai.packageName);
                    if (launch == null) continue;

                    String label;
                    try {
                        label = pm.getApplicationLabel(ai).toString();
                    } catch (Exception e) {
                        label = ai.packageName;
                    }

                    long size = queryAppSize(ai.packageName);
                    long used = lastUsed.containsKey(ai.packageName) ? lastUsed.get(ai.packageName) : 0L;
                    boolean systemApp = (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                    result.add(new AppInfo(label, ai.packageName, size, used, systemApp));
                }
            } catch (Exception ignored) {
            }

            if (sortAppsBySize) {
                Collections.sort(result, (a, b) -> Long.compare(b.sizeBytes, a.sizeBytes));
            } else {
                Collections.sort(result, (a, b) -> a.label.compareToIgnoreCase(b.label));
            }

            handler.post(() -> {
                installedApps.clear();
                installedApps.addAll(result);
                if ("APPS".equals(currentScreen)) {
                    showAppStorage();
                }
            });
        });
    }

    private Map<String, Long> getLastUsedMap() {
        Map<String, Long> map = new HashMap<>();
        if (!hasUsageAccess()) return map;

        try {
            UsageStatsManager manager = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
            long end = System.currentTimeMillis();
            long start = end - 365L * 24L * 60L * 60L * 1000L;
            List<UsageStats> stats = manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end);
            if (stats != null) {
                for (UsageStats s : stats) {
                    long previous = map.containsKey(s.getPackageName()) ? map.get(s.getPackageName()) : 0L;
                    if (s.getLastTimeUsed() > previous) {
                        map.put(s.getPackageName(), s.getLastTimeUsed());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    private long queryAppSize(String packageName) {
        if (Build.VERSION.SDK_INT < 26 || !hasUsageAccess()) return -1L;

        try {
            StorageStatsManager manager = (StorageStatsManager) getSystemService(Context.STORAGE_STATS_SERVICE);
            StorageStats stats = manager.queryStatsForPackage(
                    StorageManager.UUID_DEFAULT,
                    packageName,
                    android.os.Process.myUserHandle()
            );
            return stats.getAppBytes() + stats.getDataBytes() + stats.getCacheBytes();
        } catch (Exception e) {
            return -1L;
        }
    }

    private void renderAppRows() {
        if (!"APPS".equals(currentScreen) || appListContainer == null) return;

        appListContainer.removeAllViews();
        int shown = 0;

        for (AppInfo app : installedApps) {
            if (!matchesAppSearch(app)) continue;
            shown++;

            LinearLayout row = horizontal();
            row.setPadding(dp(8), dp(8), dp(8), dp(8));
            row.setBackground(panelBackground(CARD, 12));

            CheckBox cb = new CheckBox(this);
            cb.setButtonTintList(ColorStateList.valueOf(NEON));
            cb.setChecked(app.selected);
            cb.setOnCheckedChangeListener((b, checked) -> app.selected = checked);
            row.addView(cb);

            LinearLayout details = vertical();
            details.addView(text(app.label, 12, WHITE, true));
            details.addView(text(app.packageName, 8.5f, MUTED, false));

            String size = app.sizeBytes >= 0 ? formatSize(app.sizeBytes) : "Size unavailable";
            String last = app.lastUsed > 0
                    ? "Last used " + relativeTime(app.lastUsed)
                    : (hasUsageAccess() ? "No recent usage" : "Usage access off");
            String tag = app.systemApp ? "  •  System app" : "";

            details.addView(text(size + "  •  " + last + tag, 9.5f, MUTED, false));
            row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));

            Button remove = button(app.systemApp ? "Info" : "Remove", false);
            remove.setTextSize(9.5f);
            row.addView(remove, lp(dp(64), dp(36)));
            remove.setOnClickListener(v -> {
                if (app.systemApp) {
                    openAppDetailsForUninstall(app.packageName);
                } else {
                    uninstallQueue.clear();
                    uninstallQueue.add(app.packageName);
                    uninstallIndex = 0;
                    launchNextUninstall();
                }
            });

            LinearLayout.LayoutParams rlp = lp(-1, -2);
            rlp.setMargins(0, dp(2), 0, dp(2));
            appListContainer.addView(row, rlp);
        }

        if (shown == 0) {
            appListContainer.addView(text("No matching apps found.", 12, MUTED, false));
        }
    }

    private void beginUninstall() {
        uninstallQueue.clear();
        for (AppInfo app : installedApps) {
            if (app.selected && matchesAppSearch(app)) {
                uninstallQueue.add(app.packageName);
            }
        }

        if (uninstallQueue.isEmpty()) {
            Toast.makeText(this, "Select at least one app.", Toast.LENGTH_SHORT).show();
            return;
        }

        uninstallIndex = 0;
        Toast.makeText(this, "Android will ask you to confirm each uninstall.", Toast.LENGTH_LONG).show();
        launchNextUninstall();
    }

    private void launchNextUninstall() {
        if (uninstallIndex >= uninstallQueue.size()) {
            uninstallQueue.clear();
            uninstallIndex = 0;
            loadInstalledApps();
            return;
        }

        String packageName = uninstallQueue.get(uninstallIndex);
        returningFromExternalScreen = true;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                Intent callbackIntent = new Intent(this, MainActivity.class);
                callbackIntent.setAction(ACTION_UNINSTALL_RESULT);
                PendingIntent pendingIntent = PendingIntent.getActivity(
                        this,
                        REQUEST_UNINSTALL + uninstallIndex,
                        callbackIntent,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                                ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                                : PendingIntent.FLAG_UPDATE_CURRENT
                );
                PackageInstaller installer = getPackageManager().getPackageInstaller();
                installer.uninstall(packageName, pendingIntent.getIntentSender());
                return;
            }
        } catch (Exception ignored) {
        }

        openAppDetailsForUninstall(packageName);
    }

    private void openAppDetailsForUninstall(String packageName) {
        try {
            returningFromExternalScreen = true;
            Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            details.setData(Uri.parse("package:" + packageName));
            startActivityForResult(details, REQUEST_UNINSTALL);
        } catch (Exception e) {
            uninstallIndex++;
            launchNextUninstall();
        }
    }

    // ==================== APP LOCKER (PIN GATE + SETUP) ====================

    private SharedPreferences getLockPreferences() {
        return getSharedPreferences("droidtidy_lock", MODE_PRIVATE);
    }

    private boolean isPinEnabled() {
        return getLockPreferences().getBoolean("enabled", false);
    }

    private byte[] createSalt() {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    private byte[] hashPin(String pin, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, 120000, 256);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return factory.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private boolean verifyPin(String pin) {
        try {
            String saltText = getLockPreferences().getString("salt", null);
            String hashText = getLockPreferences().getString("hash", null);
            if (saltText == null || hashText == null) return false;

            byte[] salt = Base64.decode(saltText, Base64.NO_WRAP);
            byte[] expected = Base64.decode(hashText, Base64.NO_WRAP);
            byte[] actual = hashPin(pin, salt);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception e) {
            return false;
        }
    }

    private void savePin(String pin) throws Exception {
        byte[] salt = createSalt();
        byte[] hash = hashPin(pin, salt);

        getLockPreferences().edit()
                .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("hash", Base64.encodeToString(hash, Base64.NO_WRAP))
                .putBoolean("enabled", true)
                .apply();
    }

    private void showPinGate() {
        pinScreenVisible = true;
        currentScreen = "PIN_GATE";
        setPage(false, false);

        LinearLayout container = vertical();
        container.setGravity(Gravity.CENTER);
        container.setPadding(dp(24), dp(20), dp(24), dp(20));

        container.addView(new VectorIconView(this, "LOCKER", NEON), lp(dp(56), dp(56)));
        gap(container, 10);

        TextView logo = text("DroidTidy", 26, WHITE, true);
        logo.setGravity(Gravity.CENTER);
        container.addView(logo);
        gap(container, 4);

        TextView heading = text("APP LOCKED", 12, NEON, true);
        heading.setGravity(Gravity.CENTER);
        container.addView(heading);
        gap(container, 6);

        TextView desc = text("Enter your PIN to unlock DroidTidy.", 12, MUTED, false);
        desc.setGravity(Gravity.CENTER);
        container.addView(desc);
        gap(container, 18);

        EditText pin = new EditText(this);
        pin.setSingleLine(true);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setHint("Enter PIN");
        pin.setHintTextColor(MUTED);
        pin.setTextColor(WHITE);
        pin.setGravity(Gravity.CENTER);
        pin.setBackground(solidBackground(CARD_ALT, 12));
        container.addView(pin, lp(-1, dp(50)));
        gap(container, 12);

        Button unlock = button("UNLOCK", true);
        container.addView(unlock, lp(-1, dp(46)));
        gap(container, 8);

        TextView error = text("", 11, DANGER, false);
        error.setGravity(Gravity.CENTER);
        container.addView(error);

        unlock.setOnClickListener(v -> {
            String value = pin.getText().toString();
            if (verifyPin(value)) {
                pinVerified = true;
                pinScreenVisible = false;
                showDashboard();
            } else {
                error.setText("Incorrect PIN. Try again.");
                pin.setText("");
            }
        });

        pin.setOnEditorActionListener((v, actionId, event) -> {
            unlock.performClick();
            return true;
        });

        page.addView(container, new LinearLayout.LayoutParams(-1, -1));
    }

    private void showAppLocker() {
        currentScreen = "LOCKER";
        setPage(true, true);
        addTopHeader("App Locker", false, this::showDashboard);

        gap(page, 12);

        LinearLayout info = card();
        info.addView(text("Protect DroidTidy with a PIN", 15, NEON, true));
        gap(info, 6);
        info.addView(text(
                "Locks DroidTidy whenever you reopen it. Standard Android apps cannot silently lock other third-party apps in the background.",
                11, MUTED, false
        ));
        gap(info, 10);

        boolean enabled = isPinEnabled();
        info.addView(text(
                enabled ? "PIN protection is ACTIVE" : "PIN protection is OFF",
                12, enabled ? NEON : MUTED, true
        ));
        gap(info, 10);

        EditText currentPin = new EditText(this);
        currentPin.setSingleLine(true);
        currentPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        currentPin.setHint(enabled ? "Current PIN" : "Optional: current PIN");
        currentPin.setHintTextColor(MUTED);
        currentPin.setTextColor(WHITE);
        currentPin.setPadding(dp(12), 0, dp(12), 0);
        currentPin.setBackground(solidBackground(CARD_ALT, 12));
        info.addView(currentPin, lp(-1, dp(46)));
        gap(info, 8);

        EditText newPin = new EditText(this);
        newPin.setSingleLine(true);
        newPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        newPin.setHint("New PIN (4–8 digits)");
        newPin.setHintTextColor(MUTED);
        newPin.setTextColor(WHITE);
        newPin.setPadding(dp(12), 0, dp(12), 0);
        newPin.setBackground(solidBackground(CARD_ALT, 12));
        info.addView(newPin, lp(-1, dp(46)));
        gap(info, 10);

        Button save = button(enabled ? "Update PIN" : "Enable PIN Lock", true);
        info.addView(save, lp(-1, dp(44)));
        save.setOnClickListener(v -> {
            String oldVal = currentPin.getText().toString();
            String newVal = newPin.getText().toString();

            if (enabled && !verifyPin(oldVal)) {
                Toast.makeText(this, "Current PIN is incorrect.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!newVal.matches("[0-9]{4,8}")) {
                Toast.makeText(this, "Enter a PIN with 4 to 8 digits.", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                savePin(newVal);
                Toast.makeText(this, "PIN lock saved.", Toast.LENGTH_SHORT).show();
                showAppLocker();
            } catch (Exception e) {
                Toast.makeText(this, "Could not save PIN.", Toast.LENGTH_LONG).show();
            }
        });

        gap(info, 8);

        Button disable = button("Disable PIN Lock", false);
        info.addView(disable, lp(-1, dp(42)));
        disable.setOnClickListener(v -> {
            if (!enabled) {
                Toast.makeText(this, "PIN lock is already off.", Toast.LENGTH_SHORT).show();
                return;
            }
            String oldVal = currentPin.getText().toString();
            if (!verifyPin(oldVal)) {
                Toast.makeText(this, "Enter your current PIN first.", Toast.LENGTH_SHORT).show();
                return;
            }
            getLockPreferences().edit().clear().apply();
            pinVerified = true;
            Toast.makeText(this, "PIN lock disabled.", Toast.LENGTH_SHORT).show();
            showAppLocker();
        });

        page.addView(info);
    }

    // ==================== BATTERY SCREEN ====================

    private void showBatteryScreen() {
        currentScreen = "BATTERY";
        setPage(true, true);
        addTopHeader("Battery", false, this::showDashboard);

        gap(page, 12);

        Intent batteryStatus = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1;
        int scale = 100;
        int tempTenths = -1;
        int voltageMv = -1;
        int healthCode = BatteryManager.BATTERY_HEALTH_UNKNOWN;
        boolean charging = false;

        if (batteryStatus != null) {
            level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            tempTenths = batteryStatus.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            voltageMv = batteryStatus.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            healthCode = batteryStatus.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN);
            int status = batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
        }

        int pct = (level >= 0 && scale > 0) ? Math.min(100, Math.max(0, level * 100 / scale)) : 0;
        String tempText = tempTenths > 0 ? String.format(Locale.US, "%.1f°C", tempTenths / 10f) : "N/A";
        String voltText = voltageMv > 0 ? String.format(Locale.US, "%.2f V", voltageMv / 1000f) : "N/A";
        String healthText = healthCode == BatteryManager.BATTERY_HEALTH_GOOD ? "Good" : "Normal";

        LinearLayout hero = card();
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.addView(new VectorIconView(this, "BATTERY", NEON), lp(dp(52), dp(52)));
        gap(hero, 6);
        hero.addView(text(pct + "%", 28, WHITE, true));
        hero.addView(text(charging ? "Charging • Health: " + healthText : "On Battery • Health: " + healthText, 11, NEON, true));
        page.addView(hero);

        gap(page, 10);

        LinearLayout metrics = horizontal();
        LinearLayout tempCard = card();
        tempCard.addView(text("TEMPERATURE", 9, MUTED, true));
        gap(tempCard, 3);
        tempCard.addView(text(tempText, 16, WHITE, true));
        metrics.addView(tempCard, new LinearLayout.LayoutParams(0, -2, 1));

        hgap(metrics, 8);

        LinearLayout voltCard = card();
        voltCard.addView(text("VOLTAGE", 9, MUTED, true));
        gap(voltCard, 3);
        voltCard.addView(text(voltText, 16, WHITE, true));
        metrics.addView(voltCard, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(metrics);

        gap(page, 10);

        Button saverBtn = button("Open Battery Saver Settings", true);
        page.addView(saverBtn, lp(-1, dp(46)));
        saverBtn.setOnClickListener(v -> openBatterySettings());

        gap(page, 12);

        LinearLayout chartCard = card();
        chartCard.addView(text("WEEKLY ACTIVITY OVERVIEW", 10, NEON, true));
        gap(chartCard, 8);
        chartCard.addView(new BatteryBarChartView(this, new float[]{0.72f, 0.84f, 0.65f, 0.78f, 0.69f, 0.88f, Math.max(0.2f, pct / 100f)}, NEON, CARD_ALT, MUTED), lp(-1, dp(120)));
        page.addView(chartCard);
    }

    private void openBatterySettings() {
        Intent i = new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS);
        if (i.resolveActivity(getPackageManager()) == null) {
            i = new Intent(Settings.ACTION_SETTINGS);
        }
        try {
            returningFromExternalScreen = true;
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Battery settings are unavailable on this device.", Toast.LENGTH_SHORT).show();
        }
    }

    // ==================== SETTINGS & ABOUT ====================

    private void showSettings() {
        currentScreen = "SETTINGS";
        setPage(true, true);
        addTopHeader("Settings", false, this::showDashboard);

        gap(page, 12);

        LinearLayout genCard = card();
        genCard.addView(text("GENERAL", 10, NEON, true));
        gap(genCard, 8);

        LinearLayout viewRow = horizontal();
        viewRow.addView(text("Default media view: " + (listMode ? "List" : "Grid"), 12, WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        Switch modeSwitch = new Switch(this);
        modeSwitch.setChecked(listMode);
        modeSwitch.setThumbTintList(ColorStateList.valueOf(NEON));
        modeSwitch.setOnCheckedChangeListener((b, isChecked) -> {
            listMode = isChecked;
            Toast.makeText(this, "View set to " + (listMode ? "List" : "Grid"), Toast.LENGTH_SHORT).show();
        });
        viewRow.addView(modeSwitch);
        genCard.addView(viewRow);
        page.addView(genCard);

        gap(page, 10);

        LinearLayout secCard = card();
        secCard.addView(text("SECURITY & PRIVACY", 10, NEON, true));
        gap(secCard, 8);

        Button pinBtn = button(isPinEnabled() ? "Manage PIN Lock (Active)" : "Set Up PIN Lock", false);
        secCard.addView(pinBtn, lp(-1, dp(42)));
        pinBtn.setOnClickListener(v -> showAppLocker());

        gap(secCard, 8);

        Button usageBtn = button("Usage Access Permissions", false);
        secCard.addView(usageBtn, lp(-1, dp(42)));
        usageBtn.setOnClickListener(v -> requestUsageAccess());
        page.addView(secCard);

        gap(page, 10);

        LinearLayout aboutCard = card();
        aboutCard.addView(text("ABOUT DROIDTIDY", 10, NEON, true));
        gap(aboutCard, 6);
        aboutCard.addView(text("Version: 1.0  •  Package: com.cleanmate.app", 11.5f, WHITE, true));
        aboutCard.addView(text("Your files stay on your device. Always review before deleting.", 10.5f, MUTED, false));
        gap(aboutCard, 8);

        Button shareBtn = button("Share DroidTidy", true);
        aboutCard.addView(shareBtn, lp(-1, dp(42)));
        shareBtn.setOnClickListener(v -> shareApp());
        page.addView(aboutCard);
    }

    private void shareApp() {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "DroidTidy");
        i.putExtra(Intent.EXTRA_TEXT,
                "Check out DroidTidy — Phone Cleaner & Storage Manager.\n"
                        + "https://github.com/thabisokhutlane26-oss/CleanMate");
        startActivity(Intent.createChooser(i, "Share DroidTidy"));
    }

    // ==================== HELPERS & CUSTOM VIEWS ====================

    private String relativeTime(long timestamp) {
        long diff = Math.max(0L, System.currentTimeMillis() - timestamp);
        long days = diff / (24L * 60L * 60L * 1000L);
        if (days == 0L) return "today";
        if (days == 1L) return "yesterday";
        if (days < 30L) return days + " days ago";
        long months = days / 30L;
        if (months < 12L) return months + (months == 1L ? " month ago" : " months ago");
        long years = days / 365L;
        return years + (years == 1L ? " year ago" : " years ago");
    }

    private String formatSize(long bytes) {
        if (bytes < 0L) return "Unavailable";
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }

    private static class BatteryBarChartView extends View {
        private final float[] values;
        private final String[] days = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BatteryBarChartView(Context context, float[] values, int barColor, int trackColor, int labelColor) {
            super(context);
            this.values = values;
            barPaint.setColor(barColor);
            trackPaint.setColor(trackColor);
            labelPaint.setColor(labelColor);
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTextSize(context.getResources().getDisplayMetrics().scaledDensity * 10f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float labelHeight = labelPaint.getTextSize() + 10f;
            float chartHeight = Math.max(20f, h - labelHeight - 8f);
            int cols = Math.min(values.length, days.length);
            float colWidth = w / cols;
            float barWidth = colWidth * 0.45f;

            for (int i = 0; i < cols; i++) {
                float cx = colWidth * i + colWidth / 2f;
                float left = cx - barWidth / 2f;
                float right = cx + barWidth / 2f;

                canvas.drawRoundRect(new RectF(left, 6f, right, 6f + chartHeight), 8f, 8f, trackPaint);

                float ratio = Math.max(0.05f, Math.min(1f, values[i]));
                float top = 6f + chartHeight * (1f - ratio);
                canvas.drawRoundRect(new RectF(left, top, right, 6f + chartHeight), 8f, 8f, barPaint);

                canvas.drawText(days[i], cx, h - 4f, labelPaint);
            }
        }
    }

    private static class VectorIconView extends View {
        private final String key;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        VectorIconView(Context context, String key, int color) {
            super(context);
            this.key = key;
            float d = context.getResources().getDisplayMetrics().density;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(d * 1.9f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);

            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h);
            float cx = w / 2f;
            float cy = h / 2f;
            float r = s * 0.36f;

            switch (key) {
                case "SHIELD": {
                    Path shield = new Path();
                    shield.moveTo(cx, cy - r);
                    shield.lineTo(cx + r * 0.85f, cy - r * 0.55f);
                    shield.lineTo(cx + r * 0.7f, cy + r * 0.45f);
                    shield.lineTo(cx, cy + r);
                    shield.lineTo(cx - r * 0.7f, cy + r * 0.45f);
                    shield.lineTo(cx - r * 0.85f, cy - r * 0.55f);
                    shield.close();
                    canvas.drawPath(shield, stroke);
                    canvas.drawLine(cx - r * 0.3f, cy + r * 0.05f, cx - r * 0.05f, cy + r * 0.32f, stroke);
                    canvas.drawLine(cx - r * 0.05f, cy + r * 0.32f, cx + r * 0.38f, cy - r * 0.22f, stroke);
                    break;
                }
                case "CHECK_CIRCLE": {
                    canvas.drawCircle(cx, cy, r * 1.05f, stroke);
                    canvas.drawLine(cx - r * 0.4f, cy + r * 0.05f, cx - r * 0.08f, cy + r * 0.42f, stroke);
                    canvas.drawLine(cx - r * 0.08f, cy + r * 0.42f, cx + r * 0.48f, cy - r * 0.32f, stroke);
                    break;
                }
                case "HOME": {
                    Path roof = new Path();
                    roof.moveTo(cx - r * 0.9f, cy);
                    roof.lineTo(cx, cy - r * 0.85f);
                    roof.lineTo(cx + r * 0.9f, cy);
                    canvas.drawPath(roof, stroke);
                    canvas.drawRoundRect(new RectF(cx - r * 0.65f, cy - r * 0.05f, cx + r * 0.65f, cy + r * 0.9f),
                            s * 0.05f, s * 0.05f, stroke);
                    break;
                }
                case "SETTINGS": {
                    canvas.drawCircle(cx, cy, r * 0.72f, stroke);
                    canvas.drawCircle(cx, cy, r * 0.25f, fill);
                    break;
                }
                case "DUPLICATES": {
                    canvas.drawRoundRect(new RectF(cx - r, cy - r, cx + r * 0.55f, cy + r * 0.7f),
                            s * 0.06f, s * 0.06f, stroke);
                    canvas.drawRoundRect(new RectF(cx - r * 0.45f, cy - r * 0.55f, cx + r, cy + r),
                            s * 0.06f, s * 0.06f, stroke);
                    break;
                }
                case "SIMILAR": {
                    canvas.drawRoundRect(new RectF(cx - r, cy - r * 0.8f, cx + r, cy + r * 0.8f),
                            s * 0.07f, s * 0.07f, stroke);
                    canvas.drawCircle(cx - r * 0.4f, cy - r * 0.25f, s * 0.06f, fill);
                    Path p = new Path();
                    p.moveTo(cx - r * 0.75f, cy + r * 0.55f);
                    p.lineTo(cx - r * 0.15f, cy - r * 0.05f);
                    p.lineTo(cx + r * 0.25f, cy + r * 0.3f);
                    p.lineTo(cx + r * 0.55f, cy + r * 0.05f);
                    p.lineTo(cx + r * 0.75f, cy + r * 0.55f);
                    p.close();
                    canvas.drawPath(p, fill);
                    break;
                }
                case "OLD": {
                    canvas.drawRoundRect(new RectF(cx - r, cy - r * 0.75f, cx + r, cy + r * 0.9f),
                            s * 0.07f, s * 0.07f, stroke);
                    canvas.drawLine(cx - r, cy - r * 0.25f, cx + r, cy - r * 0.25f, stroke);
                    canvas.drawLine(cx - r * 0.45f, cy - r, cx - r * 0.45f, cy - r * 0.55f, stroke);
                    canvas.drawLine(cx + r * 0.45f, cy - r, cx + r * 0.45f, cy - r * 0.55f, stroke);
                    break;
                }
                case "LARGE": {
                    Path bag = new Path();
                    bag.moveTo(cx - r * 0.8f, cy + r * 0.9f);
                    bag.lineTo(cx + r * 0.8f, cy + r * 0.9f);
                    bag.lineTo(cx + r * 0.65f, cy - r * 0.35f);
                    bag.lineTo(cx - r * 0.65f, cy - r * 0.35f);
                    bag.close();
                    canvas.drawPath(bag, stroke);
                    canvas.drawArc(new RectF(cx - r * 0.35f, cy - r * 0.9f, cx + r * 0.35f, cy - r * 0.1f),
                            180f, 180f, false, stroke);
                    break;
                }
                case "SCREENSHOTS": {
                    canvas.drawRoundRect(new RectF(cx - r * 0.65f, cy - r, cx + r * 0.65f, cy + r),
                            s * 0.08f, s * 0.08f, stroke);
                    canvas.drawLine(cx - r * 0.25f, cy + r * 0.72f, cx + r * 0.25f, cy + r * 0.72f, stroke);
                    break;
                }
                case "VIDEOS": {
                    canvas.drawRoundRect(new RectF(cx - r, cy - r * 0.65f, cx + r * 0.45f, cy + r * 0.65f),
                            s * 0.07f, s * 0.07f, stroke);
                    Path tri = new Path();
                    tri.moveTo(cx + r * 0.5f, cy - r * 0.2f);
                    tri.lineTo(cx + r, cy - r * 0.55f);
                    tri.lineTo(cx + r, cy + r * 0.55f);
                    tri.close();
                    canvas.drawPath(tri, fill);
                    break;
                }
                case "AUDIO": {
                    canvas.drawCircle(cx - r * 0.35f, cy + r * 0.55f, s * 0.11f, fill);
                    canvas.drawCircle(cx + r * 0.45f, cy + r * 0.4f, s * 0.11f, fill);
                    canvas.drawLine(cx - r * 0.18f, cy + r * 0.55f, cx - r * 0.18f, cy - r * 0.65f, stroke);
                    canvas.drawLine(cx + r * 0.62f, cy + r * 0.4f, cx + r * 0.62f, cy - r * 0.8f, stroke);
                    canvas.drawLine(cx - r * 0.18f, cy - r * 0.65f, cx + r * 0.62f, cy - r * 0.8f, stroke);
                    break;
                }
                case "WHATSAPP_AUDIO": {
                    canvas.drawCircle(cx, cy, r * 0.9f, stroke);
                    canvas.drawLine(cx - r * 0.35f, cy - r * 0.2f, cx - r * 0.35f, cy + r * 0.2f, stroke);
                    canvas.drawLine(cx, cy - r * 0.45f, cx, cy + r * 0.45f, stroke);
                    canvas.drawLine(cx + r * 0.35f, cy - r * 0.2f, cx + r * 0.35f, cy + r * 0.2f, stroke);
                    break;
                }
                case "DOWNLOADS": {
                    canvas.drawLine(cx, cy - r * 0.85f, cx, cy + r * 0.45f, stroke);
                    canvas.drawLine(cx - r * 0.45f, cy + r * 0.05f, cx, cy + r * 0.5f, stroke);
                    canvas.drawLine(cx + r * 0.45f, cy + r * 0.05f, cx, cy + r * 0.5f, stroke);
                    canvas.drawLine(cx - r * 0.7f, cy + r * 0.85f, cx + r * 0.7f, cy + r * 0.85f, stroke);
                    break;
                }
                case "STORAGE": {
                    float step = r * 0.55f;
                    for (int rowIdx = -1; rowIdx <= 1; rowIdx++) {
                        for (int colIdx = -1; colIdx <= 1; colIdx++) {
                            canvas.drawRoundRect(
                                    new RectF(cx + colIdx * step - s * 0.07f, cy + rowIdx * step - s * 0.07f,
                                            cx + colIdx * step + s * 0.07f, cy + rowIdx * step + s * 0.07f),
                                    s * 0.02f, s * 0.02f, fill
                            );
                        }
                    }
                    break;
                }
                case "LOCKER": {
                    canvas.drawRoundRect(new RectF(cx - r * 0.7f, cy - r * 0.1f, cx + r * 0.7f, cy + r * 0.9f),
                            s * 0.07f, s * 0.07f, stroke);
                    canvas.drawArc(new RectF(cx - r * 0.42f, cy - r * 0.9f, cx + r * 0.42f, cy - r * 0.05f),
                            180f, 180f, false, stroke);
                    break;
                }
                case "BATTERY":
                default: {
                    Path bolt = new Path();
                    bolt.moveTo(cx + r * 0.2f, cy - r * 0.95f);
                    bolt.lineTo(cx - r * 0.55f, cy + r * 0.1f);
                    bolt.lineTo(cx + r * 0.05f, cy + r * 0.1f);
                    bolt.lineTo(cx - r * 0.2f, cy + r * 0.95f);
                    bolt.lineTo(cx + r * 0.55f, cy - r * 0.1f);
                    bolt.lineTo(cx - r * 0.05f, cy - r * 0.1f);
                    bolt.close();
                    canvas.drawPath(bolt, fill);
                    break;
                }
            }
        }
    }

    private static class FileInfo {
        final String name;
        final long size;
        final long dateModified;
        final String type;
        final Uri uri;
        final String folder;
        boolean selected;

        FileInfo(String name, long size, long dateModified, String type, Uri uri, String folder) {
            this.name = name;
            this.size = size;
            this.dateModified = dateModified;
            this.type = type;
            this.uri = uri;
            this.folder = folder == null ? "" : folder;
        }
    }

    private static class AppInfo {
        final String label;
        final String packageName;
        final long sizeBytes;
        final long lastUsed;
        final boolean systemApp;
        boolean selected;

        AppInfo(String label, String packageName, long sizeBytes, long lastUsed, boolean systemApp) {
            this.label = label;
            this.packageName = packageName;
            this.sizeBytes = sizeBytes;
            this.lastUsed = lastUsed;
            this.systemApp = systemApp;
        }
    }

    @Override
    public void onBackPressed() {
        if (!pinVerified && isPinEnabled()) {
            showPinGate();
            return;
        }

        if (!"HOME".equals(currentScreen)) {
            showDashboard();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        stopAudio();
        executor.shutdownNow();
        super.onDestroy();
    }
}
