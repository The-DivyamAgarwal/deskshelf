package com.divyam.deskshelf;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.net.Uri;
import android.text.TextUtils;
import android.content.res.Resources;
import android.util.TypedValue;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;
import java.util.HashMap;
import java.util.Map;
import java.io.InputStream;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * DeskShelf - Chromebook-style desktop launcher.
 * Shelf + app drawer (Win/Super key), freeform launch bounds,
 * Ctrl+Alt+T for Termux, hardware keyboard only (no virtual keyboard),
 * visible mouse cursor for scrcpy virtual displays.
 */
public class MainActivity extends Activity {

    static class AppEntry {
        String label; String pkg; String cls; Drawable icon;
        boolean folder; boolean shortcut;
        int x = -1, y = -1; // free desktop position (px), -1 = unplaced
    }

    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> shownApps = new ArrayList<>();
    private FrameLayout root;
    private LinearLayout drawer;
    private GridView grid;
    private EditText search;
    private TextView clockView;
    private LinearLayout trayPanel;
    private boolean drawerOpen = false;
    private final List<AppEntry> desktopApps = new ArrayList<>();
    private final List<AppEntry> shelfApps = new ArrayList<>();
    private FrameLayout desktopBox;
    private TextView stopBtn;
    private int desktopCols = 1;
    private ImageView dragGhost;
    private TextView removeHint;
    private LinearLayout shelfPinsBox;
    private LinearLayout contextPanel;
    private View menuScrim;
    private long suppressMenuUntil = 0;
    private long lastSecondaryAt = 0;
    private boolean panelScrollable = false;
    private boolean trayOpen = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private float density;
    private View wallpaperView;
    private int uiIcon = 0, uiWall = 0, uiCols = 0;
    private boolean uiTray = true;
    private boolean uiStop = false;
    private int uiTheme = 0;        // 0 Teal, 1 Graphite, 2 Sand, 3 Midnight
    private int uiIconStyle = 0;    // 0 Original, 1 Rounded, 2 Circle, 3 Mono
    private int uiGDbl = 1, uiGUp = 1, uiGDown = 2; // gesture actions
    private int uiLabelSize = 1;      // 0 Small, 1 Normal, 2 Large
    private boolean uiLabelShow = true;
    private int uiRows = 0;           // 0 Auto, else 4/5/6
    private boolean uiFree = true;    // free placement vs snap-to-grid
    private int uiDrawerCols = 0;     // 0 Auto, else 6/8/10
    private int uiDrawerIcon = 0;     // drawer icon size index
    private boolean uiDrawerSearch = true;
    private boolean uiDrawerList = false; // drawer layout: grid vs list
    private boolean uiRecent = true;  // recent apps first in drawer
    private int uiShelfH = 1;         // 0 Compact, 1 Normal, 2 Tall
    private boolean uiShelfShow = true;
    private boolean uiFolderPreview = true;
    private boolean uiFolderGrid = false; // folder open style list vs grid
    private String uiIconPack = "";   // icon pack package, "" = none
    private int uiWinSize = 1;        // 0 = 70%, 1 = 90% (zoomed out), 2 = full
    private AppEntry pendingIconEntry;
    private final Map<String, String> packMap = new HashMap<>();
    private String packMapFor = null;
    private final Map<String, Drawable> customIconCache = new HashMap<>();
    private LinearLayout shelfView;
    private Bitmap wallpaperBitmap;
    private AppWidgetHost widgetHost;
    private FrameLayout widgetLayer;
    private int pendingWidgetId = -1;

    private int dp(float v) { return Math.round(v * density); }
    // Windows-small by default: 16dp desktop icons (~32px at desktop density).
    private int iconDp() { return uiIcon == 0 ? 16 : uiIcon == 1 ? 24 : 32; }
    private int labelSp() { return uiLabelSize == 0 ? 7 : uiLabelSize == 2 ? 10 : 8; }
    private int drawerIconDp() { return uiDrawerIcon == 0 ? 20 : uiDrawerIcon == 1 ? 28 : 36; }
    private int drawerCols() {
        if (uiDrawerList) return 1;
        return uiDrawerCols > 0 ? uiDrawerCols : (uiDrawerIcon == 0 ? 8 : uiDrawerIcon == 1 ? 7 : 5);
    }
    private int shelfHeightDp() { return uiShelfH == 0 ? 38 : uiShelfH == 2 ? 56 : 46; }
    private int cellW() { return iconDp() + 54; } // wide enough for full names
    private int cellH() { return iconDp() + 46; } // icon + two label lines
    private void loadSettings() {
        SharedPreferences pr = getSharedPreferences("deskshelf", MODE_PRIVATE);
        uiIcon = pr.getInt("ui_icon", 0); uiWall = pr.getInt("ui_wall", 0);
        uiCols = pr.getInt("ui_cols", 0); uiTray = pr.getBoolean("ui_tray", true);
        uiStop = pr.getBoolean("ui_stop", false);
        uiTheme = pr.getInt("ui_theme", 0); uiIconStyle = pr.getInt("ui_iconstyle", 0);
        uiGDbl = pr.getInt("ui_g_dbl", 1); uiGUp = pr.getInt("ui_g_up", 1);
        uiIconPack = pr.getString("ui_iconpack", ""); uiWinSize = pr.getInt("ui_winsize", 1);
        uiLabelSize = pr.getInt("ui_labelsize", 1); uiLabelShow = pr.getBoolean("ui_labelshow", true);
        uiRows = pr.getInt("ui_rows", 0); uiFree = pr.getBoolean("ui_free", true);
        uiDrawerCols = pr.getInt("ui_drawercols", 0); uiDrawerIcon = pr.getInt("ui_drawericon", 0);
        uiDrawerSearch = pr.getBoolean("ui_drawersearch", true);
        uiDrawerList = pr.getBoolean("ui_drawerlist", false);
        uiRecent = pr.getBoolean("ui_recent", true);
        uiShelfH = pr.getInt("ui_shelfh", 1); uiShelfShow = pr.getBoolean("ui_shelfshow", true);
        uiFolderPreview = pr.getBoolean("ui_folderpreview", true);
        uiFolderGrid = pr.getBoolean("ui_foldergrid", false);
        uiGDown = pr.getInt("ui_g_down", 2);
    }
    private void saveSettings() {
        getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
            .putInt("ui_icon", uiIcon).putInt("ui_wall", uiWall)
            .putInt("ui_cols", uiCols).putBoolean("ui_tray", uiTray).putBoolean("ui_stop", uiStop)
            .putInt("ui_theme", uiTheme).putInt("ui_iconstyle", uiIconStyle)
            .putInt("ui_g_dbl", uiGDbl).putInt("ui_g_up", uiGUp)
            .putString("ui_iconpack", uiIconPack).putInt("ui_winsize", uiWinSize)
            .putInt("ui_labelsize", uiLabelSize).putBoolean("ui_labelshow", uiLabelShow)
            .putInt("ui_rows", uiRows).putBoolean("ui_free", uiFree)
            .putInt("ui_drawercols", uiDrawerCols).putInt("ui_drawericon", uiDrawerIcon)
            .putBoolean("ui_drawersearch", uiDrawerSearch)
            .putBoolean("ui_drawerlist", uiDrawerList).putBoolean("ui_recent", uiRecent)
            .putInt("ui_shelfh", uiShelfH).putBoolean("ui_shelfshow", uiShelfShow)
            .putBoolean("ui_folderpreview", uiFolderPreview)
            .putBoolean("ui_foldergrid", uiFolderGrid)
            .putInt("ui_g_down", uiGDown).apply();
    }
    private void applySettings() {
        saveSettings(); rebuildDesktop(); rebuildShelfPins();
        if (grid != null) { grid.setNumColumns(drawerCols());
            ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged(); }
        if (wallpaperView != null) wallpaperView.invalidate();
        if (clockView != null) clockView.setVisibility(uiTray ? View.VISIBLE : View.GONE);
        if (stopBtn != null) stopBtn.setVisibility(uiStop ? View.VISIBLE : View.GONE);
        if (shelfView != null) { shelfView.setBackgroundColor(shelfColor());
            shelfView.setVisibility(uiShelfShow ? View.VISIBLE : View.GONE);
            ViewGroup.LayoutParams slp = shelfView.getLayoutParams();
            if (slp != null) { slp.height = dp(shelfHeightDp()); shelfView.setLayoutParams(slp); } }
        if (search != null) search.setVisibility(uiDrawerSearch ? View.VISIBLE : View.GONE);
        if (drawer != null) drawer.setBackground(rounded(panelColor(), 20));
        if (trayPanel != null) trayPanel.setBackground(rounded(panelColor(), 20));
        if (search != null) { search.setBackground(rounded(buttonColor(), 24));
            search.setTextColor(textColor()); }
        if (grid != null) ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
    }

    private boolean motionEnabled() {
        try {
            return Settings.Global.getFloat(getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
        } catch (Exception e) { return true; }
    }

    // ---- Themes ----
    private int panelColor() { return new int[]{Color.rgb(32,36,40), Color.rgb(38,38,40),
            Color.rgb(242,238,230), Color.rgb(24,32,52)}[uiTheme]; }
    private int buttonColor() { return new int[]{Color.rgb(45,51,57), Color.rgb(56,56,60),
            Color.rgb(226,220,208), Color.rgb(38,50,80)}[uiTheme]; }
    private int textColor() { return uiTheme == 2 ? Color.rgb(42,38,32) : Color.WHITE; }
    private int shelfColor() { return new int[]{Color.argb(235,24,28,31),
            Color.argb(235,30,30,32), Color.argb(238,238,233,222),
            Color.argb(235,18,24,42)}[uiTheme]; }
    private int labelColor() { return uiWall == 2 && uiTheme == 2
            ? Color.rgb(42,38,32) : Color.WHITE; }
    // ---- App icon styles (global + per-app override) ----
    private int iconStyleFor(AppEntry e) {
        return getSharedPreferences("deskshelf", MODE_PRIVATE)
                .getInt("iconstyle_" + e.pkg + "/" + e.cls, uiIconStyle);
    }
    private Drawable iconFor(final AppEntry e) {
        final int style = e.folder ? 0 : iconStyleFor(e);
        final Drawable raw = baseIcon(e);
        if (style == 0 || raw == null) return raw;
        final Drawable base = raw.getConstantState() != null
                ? raw.getConstantState().newDrawable() : raw;
        return new Drawable() {
            public void draw(Canvas c) {
                RectF b = new RectF(getBounds());
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                if (style == 1 || style == 2) {
                    p.setColor(buttonColor());
                    if (style == 1) c.drawRoundRect(b, b.width() * 0.28f, b.width() * 0.28f, p);
                    else c.drawCircle(b.centerX(), b.centerY(), b.width() / 2f, p);
                    int inset = Math.round(b.width() * 0.18f);
                    base.setBounds((int) b.left + inset, (int) b.top + inset,
                            (int) b.right - inset, (int) b.bottom - inset);
                } else {
                    base.setBounds(getBounds());
                    base.setColorFilter(textColor(), PorterDuff.Mode.SRC_IN);
                }
                base.draw(c);
            }
            public void setAlpha(int a) { base.setAlpha(a); }
            public void setColorFilter(ColorFilter f) { base.setColorFilter(f); }
            public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            public int getIntrinsicWidth() { return 96; }
            public int getIntrinsicHeight() { return 96; }
        };
    }
    // ---- Icon packs + photo icons ----
    private List<String[]> installedIconPacks() {
        Map<String, String> found = new HashMap<>();
        PackageManager pm = getPackageManager();
        Intent[] probes = {
            new Intent("org.adw.launcher.THEMES"),
            new Intent(Intent.ACTION_MAIN).addCategory("com.anddoes.launcher.THEME"),
            new Intent("com.gau.go.launcherex.theme"),
            new Intent(Intent.ACTION_MAIN).addCategory("com.novalauncher.THEME"),
        };
        for (Intent probe : probes) {
            try {
                for (ResolveInfo ri : pm.queryIntentActivities(probe, 0)) {
                    String pkg = ri.activityInfo.packageName;
                    if (!pkg.equals(getPackageName()))
                        found.put(pkg, String.valueOf(ri.loadLabel(pm)));
                }
            } catch (Exception ignored) {}
        }
        List<String[]> out = new ArrayList<>();
        for (Map.Entry<String, String> en : found.entrySet())
            out.add(new String[]{en.getKey(), en.getValue()});
        Collections.sort(out, (a, b) -> a[1].compareToIgnoreCase(b[1]));
        return out;
    }
    private String iconPackLabel() {
        if (uiIconPack.isEmpty()) return "None";
        for (String[] pk : installedIconPacks()) if (pk[0].equals(uiIconPack)) return pk[1];
        return uiIconPack;
    }
    private void ensurePackMap() {
        if (uiIconPack.equals(packMapFor)) return;
        packMap.clear(); packMapFor = uiIconPack;
        if (uiIconPack.isEmpty()) return;
        try {
            Resources res = getPackageManager().getResourcesForApplication(uiIconPack);
            try (InputStream in = res.getAssets().open("appfilter.xml")) {
                XmlPullParser x = XmlPullParserFactory.newInstance().newPullParser();
                x.setInput(in, "UTF-8");
                int ev;
                while ((ev = x.next()) != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && "item".equals(x.getName())) {
                        String comp = x.getAttributeValue(null, "component");
                        String draw = x.getAttributeValue(null, "drawable");
                        if (comp != null && draw != null) {
                            // ComponentInfo{pkg/cls}
                            int a = comp.indexOf('{'), b = comp.indexOf('}');
                            String key = (a >= 0 && b > a) ? comp.substring(a + 1, b) : comp;
                            packMap.put(key, draw);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
    }
    private Drawable packDrawable(String name) {
        if (uiIconPack.isEmpty() || name == null || name.isEmpty()) return null;
        try {
            Resources res = getPackageManager().getResourcesForApplication(uiIconPack);
            int id = res.getIdentifier(name, "drawable", uiIconPack);
            if (id != 0) return res.getDrawable(id, null);
        } catch (Exception ignored) {}
        return null;
    }
    private List<String> packDrawableNames() {
        List<String> names = new ArrayList<>();
        if (uiIconPack.isEmpty()) return names;
        try {
            Resources res = getPackageManager().getResourcesForApplication(uiIconPack);
            try (InputStream in = res.getAssets().open("drawable.xml")) {
                XmlPullParser x = XmlPullParserFactory.newInstance().newPullParser();
                x.setInput(in, "UTF-8");
                int ev;
                while ((ev = x.next()) != XmlPullParser.END_DOCUMENT
                        && names.size() < 400) {
                    if (ev == XmlPullParser.START_TAG && "item".equals(x.getName())) {
                        String d = x.getAttributeValue(null, "drawable");
                        if (d != null && !names.contains(d)) names.add(d);
                    }
                }
            }
        } catch (Exception ignored) {}
        if (names.isEmpty()) { // fall back to mapped names
            ensurePackMap();
            for (String d : packMap.values())
                if (!names.contains(d) && names.size() < 400) names.add(d);
        }
        Collections.sort(names);
        return names;
    }
    /** Base icon: photo > per-app pack choice > global pack > original. */
    private Drawable baseIcon(AppEntry e) {
        if (e.folder) return folderPreviewIcon(e);
        SharedPreferences pr = getSharedPreferences("deskshelf", MODE_PRIVATE);
        String key = e.pkg + "/" + e.cls;
        String photo = pr.getString("iconphoto_" + key, "");
        if (!photo.isEmpty()) {
            Drawable d = customIconCache.get("photo:" + photo);
            if (d == null) {
                try (InputStream in = getContentResolver().openInputStream(Uri.parse(photo))) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 4;
                    Bitmap b = BitmapFactory.decodeStream(in, null, o);
                    if (b != null) {
                        d = new BitmapDrawable(getResources(), b);
                        customIconCache.put("photo:" + photo, d);
                    }
                } catch (Exception ignored) {}
            }
            if (d != null) return d;
        }
        String chosen = pr.getString("iconpackdraw_" + key, "");
        if (!chosen.isEmpty()) {
            Drawable d = packDrawable(chosen);
            if (d != null) return d;
        }
        if (!uiIconPack.isEmpty()) {
            ensurePackMap();
            Drawable d = packDrawable(packMap.get(key));
            if (d != null) return d;
        }
        return e.icon;
    }
    private void refreshIcons() {
        customIconCache.clear();
        rebuildDesktop(); rebuildShelfPins();
        if (grid != null) ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
    }
    private void showPackIconPicker(final AppEntry e) {
        if (uiIconPack.isEmpty()) {
            toast("Choose an icon pack in UI Settings first"); return;
        }
        List<String> names = packDrawableNames();
        if (names.isEmpty()) { toast("No icons found in this pack"); return; }
        LinearLayout inner = showPanel("Icon from pack: " + e.label, true);
        for (final String name : names) {
            inner.addView(menuButton(name, () -> {
                getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                        .putString("iconpackdraw_" + e.pkg + "/" + e.cls, name).apply();
                refreshIcons(); toast(e.label + " icon: " + name);
            }));
        }
        inner.addView(menuButton("Cancel", () -> {}));
        finishPanel();
    }
    // ---- Custom wallpaper image ----
    private void loadWallpaperBitmap() {
        wallpaperBitmap = null;
        String uri = getSharedPreferences("deskshelf", MODE_PRIVATE).getString("wall_uri", "");
        if (uri.isEmpty()) return;
        try (InputStream in = getContentResolver().openInputStream(Uri.parse(uri))) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            wallpaperBitmap = BitmapFactory.decodeStream(in, null, o);
        } catch (Exception ignored) {}
    }
    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == 42) { // widget picker
            int id = data != null ? data.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) : pendingWidgetId;
            if (result == RESULT_OK && id >= 0) {
                AppWidgetProviderInfo info = AppWidgetManager.getInstance(this)
                        .getAppWidgetInfo(id);
                if (info != null && info.configure != null) {
                    pendingWidgetId = id;
                    Intent cfg = new Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                            .setComponent(info.configure)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
                    try { startActivityForResult(cfg, 43); return; }
                    catch (Exception ignored) {}
                }
                finishAddWidget(id);
            } else if (id >= 0 && widgetHost != null) widgetHost.deleteAppWidgetId(id);
            pendingWidgetId = -1;
            return;
        }
        if (req == 43) { // widget configure
            if (result == RESULT_OK && pendingWidgetId >= 0) finishAddWidget(pendingWidgetId);
            else if (pendingWidgetId >= 0 && widgetHost != null)
                widgetHost.deleteAppWidgetId(pendingWidgetId);
            pendingWidgetId = -1;
            return;
        }
        if (req == 41 && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try { getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                    .putString("wall_uri", uri.toString()).apply();
            uiWall = 3; loadWallpaperBitmap(); applySettings();
            toast("Wallpaper image set");
        }
        if (req == 45 && result == RESULT_OK && data != null && data.getData() != null) {
            try (java.io.OutputStream out =
                    getContentResolver().openOutputStream(data.getData())) {
                StringBuilder sb = new StringBuilder("# DeskShelf backup\n");
                for (Map.Entry<String, ?> en : getSharedPreferences("deskshelf", MODE_PRIVATE)
                        .getAll().entrySet()) {
                    Object v = en.getValue();
                    String type = v instanceof Boolean ? "b" : v instanceof Integer ? "i" : "s";
                    sb.append(type).append(" ").append(en.getKey()).append("=")
                      .append(String.valueOf(v).replace("\\", "\\\\")
                              .replace("\n", "\\n")).append("\n");
                }
                out.write(sb.toString().getBytes("UTF-8"));
                toast("Backup exported");
            } catch (Exception ex) { toast("Backup export failed"); }
        }
        if (req == 46 && result == RESULT_OK && data != null && data.getData() != null) {
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                SharedPreferences.Editor ed =
                        getSharedPreferences("deskshelf", MODE_PRIVATE).edit();
                int count = 0, skipped = 0;
                for (String rawLine : bos.toString("UTF-8").split("\n")) {
                    // Tolerate CRLF-edited backups: a trailing \r would
                    // flip every boolean to false via parseBoolean.
                    String line = rawLine.endsWith("\r")
                            ? rawLine.substring(0, rawLine.length() - 1)
                            : rawLine;
                    if (line.length() < 4 || line.charAt(1) != ' ') continue;
                    int eq = line.indexOf('=', 2); if (eq < 0) continue;
                    String key = line.substring(2, eq);
                    String val = line.substring(eq + 1)
                            .replace("\\\\", "\u0001").replace("\\n", "\n")
                            .replace("\u0001", "\\");
                    char t = line.charAt(0);
                    // One malformed line must not abort the whole import.
                    try {
                        if (t == 'b') {
                            if (!val.equals("true") && !val.equals("false"))
                                throw new IllegalArgumentException(val);
                            ed.putBoolean(key, Boolean.parseBoolean(val));
                        } else if (t == 'i') {
                            ed.putInt(key, Integer.parseInt(val.trim()));
                        } else if (t == 's') {
                            ed.putString(key, val);
                        } else {
                            skipped++; continue;
                        }
                    } catch (Exception bad) { skipped++; continue; }
                    count++;
                }
                ed.apply();
                loadSettings(); desktopApps.clear(); shelfApps.clear(); loadLayout(); loadWallpaperBitmap();
                packMapFor = null; applySettings(); refreshIcons();
                toast("Backup imported (" + count + " entries"
                        + (skipped > 0 ? ", " + skipped + " skipped" : "")
                        + ")");
            } catch (Exception ex) { toast("Backup import failed"); }
        }
        if (req == 44 && result == RESULT_OK && data != null && data.getData() != null
                && pendingIconEntry != null) {
            Uri uri = data.getData();
            try { getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
            getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                    .putString("iconphoto_" + pendingIconEntry.pkg + "/"
                            + pendingIconEntry.cls, uri.toString()).apply();
            toast(pendingIconEntry.label + " icon set from photo");
            pendingIconEntry = null; refreshIcons();
        }
    }
    // ---- Gestures ----
    private static final String[] GESTURE_ACTIONS =
            {"None", "Open drawer", "UI Settings", "Termux", "Refresh", "Stop DeskShelf"};
    private void runGesture(int action) {
        switch (action) {
            case 1: if (!drawerOpen) toggleDrawer(); break;
            case 2: showUiSettings(); break;
            case 3: launchTermux(); break;
            case 4: loadApps(); filterApps(""); rebuildDesktop(); rebuildShelfPins();
                    toast("Refreshed"); break;
            case 5: stopAndExit(); break;
            default: break;
        }
    }

    // ---- Widgets (real AppWidgetHost) ----
    private void addWidgetFlow() {
        if (widgetHost == null) widgetHost = new AppWidgetHost(this, 1024);
        pendingWidgetId = widgetHost.allocateAppWidgetId();
        Intent pick = new Intent(AppWidgetManager.ACTION_APPWIDGET_PICK)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId);
        try { startActivityForResult(pick, 42); }
        catch (Exception e) {
            widgetHost.deleteAppWidgetId(pendingWidgetId); pendingWidgetId = -1;
            toast("No widget picker available on this device");
        }
    }
    private void finishAddWidget(int id) {
        AppWidgetProviderInfo info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id);
        if (info == null) { widgetHost.deleteAppWidgetId(id); toast("Widget unavailable"); return; }
        int wDp = info.minWidth, hDp = info.minHeight;
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            if (info.targetCellWidth > 0) wDp = info.targetCellWidth * 80 + 30;
            if (info.targetCellHeight > 0) hDp = info.targetCellHeight * 80 + 30;
        }
        wDp = Math.max(Math.max(120, info.minResizeWidth),
                Math.min(info.maxResizeWidth > 0 ? info.maxResizeWidth : 640, wDp));
        hDp = Math.max(Math.max(70, info.minResizeHeight),
                Math.min(info.maxResizeHeight > 0 ? info.maxResizeHeight : 480, hDp));
        int w = dp(wDp);
        int h = dp(hDp) + dp(18);
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        addWidgetView(id, info, Math.max(dp(10), (sw - w) / 2),
                Math.max(dp(10), (sh - h) / 3), w, h);
        saveWidgets();
        toast("Widget added - drag its top bar to move, corner to resize, long-press bar to remove");
    }
    private void addWidgetView(final int id, AppWidgetProviderInfo info,
                               int x, int y, int w, int h) {
        if (widgetHost == null) widgetHost = new AppWidgetHost(this, 1024);
        final FrameLayout box = new FrameLayout(this);
        box.setBackground(rounded(panelColor(), 12));
        box.setElevation(dp(6));
        box.setTag(id);
        final AppWidgetHostView hostView = widgetHost.createView(this, id, info);
        hostView.setAppWidget(id, info);
        hostView.setPadding(0, 0, 0, 0);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-1, -1);
        hlp.topMargin = dp(18);
        box.addView(hostView, hlp);
        // Drag handle: move; long-press or right-click removes.
        TextView handle = new TextView(this);
        handle.setText("  " + (info.loadLabel(getPackageManager())));
        handle.setTextSize(9); handle.setTextColor(textColor());
        handle.setSingleLine(true); handle.setEllipsize(TextUtils.TruncateAt.END);
        handle.setBackground(rounded(buttonColor(), 8));
        handle.setPadding(dp(6), dp(2), dp(6), dp(2));
        box.addView(handle, new FrameLayout.LayoutParams(-1, dp(18)));
        handle.setOnLongClickListener(v -> { removeWidget(box, id); return true; });
        handle.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY; int startX, startY;
            public boolean onTouch(View v, MotionEvent ev) {
                if ((ev.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0
                        && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    removeWidget(box, id); return true;
                }
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX(); downY = ev.getRawY();
                        startX = lp.leftMargin; startY = lp.topMargin; return false;
                    case MotionEvent.ACTION_MOVE:
                        int sw2 = getResources().getDisplayMetrics().widthPixels;
                        int sh2 = getResources().getDisplayMetrics().heightPixels;
                        lp.leftMargin = Math.max(0, Math.min(sw2 - lp.width,
                                startX + Math.round(ev.getRawX() - downX)));
                        lp.topMargin = Math.max(0, Math.min(sh2 - dp(50) - lp.height,
                                startY + Math.round(ev.getRawY() - downY)));
                        box.setLayoutParams(lp); return true;
                    case MotionEvent.ACTION_UP: saveWidgets(); return true;
                }
                return false;
            }
        });
        // Resize corner.
        TextView corner = new TextView(this);
        corner.setText("◢"); corner.setTextSize(11); corner.setTextColor(textColor());
        corner.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(22), dp(22));
        clp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        box.addView(corner, clp);
        corner.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY; int startW, startH;
            public boolean onTouch(View v, MotionEvent ev) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX(); downY = ev.getRawY();
                        startW = lp.width; startH = lp.height; return true;
                    case MotionEvent.ACTION_MOVE:
                        lp.width = Math.max(dp(Math.max(90, info.minResizeWidth)),
                                startW + Math.round(ev.getRawX() - downX));
                        if (info.maxResizeWidth > 0)
                            lp.width = Math.min(dp(info.maxResizeWidth), lp.width);
                        lp.height = Math.max(dp(Math.max(70, info.minResizeHeight)) + dp(18),
                                startH + Math.round(ev.getRawY() - downY));
                        if (info.maxResizeHeight > 0)
                            lp.height = Math.min(dp(info.maxResizeHeight) + dp(18), lp.height);
                        box.setLayoutParams(lp);
                        reportWidgetSize(hostView, lp.width, lp.height);
                        return true;
                    case MotionEvent.ACTION_UP:
                        reportWidgetSize(hostView, lp.width, lp.height);
                        saveWidgets(); return true;
                }
                return false;
            }
        });
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        w = Math.min(w, sw - dp(20)); h = Math.min(h, sh - dp(70));
        x = Math.max(0, Math.min(x, sw - w));
        y = Math.max(0, Math.min(y, sh - dp(50) - h));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = x; lp.topMargin = y;
        widgetLayer.addView(box, lp);
        final int fw = w, fh = h;
        hostView.post(() -> reportWidgetSize(hostView, fw, fh));
    }
    private void reportWidgetSize(AppWidgetHostView hv, int wPx, int hPx) {
        int wDp = Math.max(40, Math.round(wPx / density));
        int hDp = Math.max(40, Math.round((hPx - dp(18)) / density));
        try { hv.updateAppWidgetSize(null, wDp, hDp, wDp, hDp); }
        catch (Exception ignored) {}
    }
    private void removeWidget(View box, int id) {
        widgetLayer.removeView(box);
        if (widgetHost != null) widgetHost.deleteAppWidgetId(id);
        saveWidgets(); toast("Widget removed");
    }
    private void saveWidgets() {
        if (widgetLayer == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < widgetLayer.getChildCount(); i++) {
            View box = widgetLayer.getChildAt(i);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
            sb.append(box.getTag()).append(',').append(lp.leftMargin).append(',')
              .append(lp.topMargin).append(',').append(lp.width).append(',')
              .append(lp.height).append('\n');
        }
        getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                .putString("widgets", sb.toString()).apply();
    }
    private void restoreWidgets() {
        String saved = getSharedPreferences("deskshelf", MODE_PRIVATE)
                .getString("widgets", "");
        if (saved.isEmpty()) return;
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        for (String line : saved.split("\n")) {
            try {
                String[] f = line.trim().split(",");
                if (f.length != 5) continue;
                int id = Integer.parseInt(f[0]);
                AppWidgetProviderInfo info = mgr.getAppWidgetInfo(id);
                if (info == null) {
                    if (widgetHost == null) widgetHost = new AppWidgetHost(this, 1024);
                    widgetHost.deleteAppWidgetId(id); continue;
                }
                addWidgetView(id, info, Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                        Integer.parseInt(f[3]), Integer.parseInt(f[4]));
            } catch (Exception ignored) {}
        }
        saveWidgets();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        // No virtual keyboard: hardware keyboard assumed.
        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                        | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        loadSettings();
        loadWallpaperBitmap();
        loadApps();
        loadLayout();
        buildUi();
        startClock();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (widgetHost == null) widgetHost = new AppWidgetHost(this, 1024);
        try { widgetHost.startListening(); } catch (Exception ignored) {}
        hideKeyboard();
        if (root != null) root.requestFocus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (widgetHost != null) try { widgetHost.stopListening(); } catch (Exception ignored) {}
    }
    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && getCurrentFocus() != null)
                imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        } catch (Exception ignored) {}
    }

    private void loadApps() {
        allApps.clear(); shownApps.clear();
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            if (ri.activityInfo.packageName.equals(getPackageName())) continue;
            AppEntry e = new AppEntry();
            e.label = String.valueOf(ri.loadLabel(pm));
            e.pkg = ri.activityInfo.packageName;
            e.cls = ri.activityInfo.name;
            try { e.icon = ri.loadIcon(pm); } catch (Exception ex) { e.icon = null; }
            allApps.add(e);
        }
        Collections.sort(allApps, (a, b) -> a.label.compareToIgnoreCase(b.label));
        shownApps.addAll(allApps);
    }

    private AppEntry findApp(String... pkgs) {
        for (String p : pkgs)
            for (AppEntry e : allApps) if (e.pkg.equals(p)) return e;
        return null;
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);

        // Wallpaper: solid deep teal-graphite with quiet geometric shapes. No gradient slop.
        wallpaperView = new View(this) {
            @Override protected void onDraw(Canvas c) {
                super.onDraw(c);
                if (uiWall == 3 && wallpaperBitmap != null) {
                    float scale = Math.max((float) getWidth() / wallpaperBitmap.getWidth(),
                            (float) getHeight() / wallpaperBitmap.getHeight());
                    float w = wallpaperBitmap.getWidth() * scale;
                    float h = wallpaperBitmap.getHeight() * scale;
                    c.drawBitmap(wallpaperBitmap, null,
                            new RectF((getWidth() - w) / 2f, (getHeight() - h) / 2f,
                                    (getWidth() + w) / 2f, (getHeight() + h) / 2f),
                            new Paint(Paint.FILTER_BITMAP_FLAG));
                    return;
                }
                // ChromeOS-style abstract wallpaper: layered solid arcs, no gradient.
                int[][] themes = {{32,54,66,38,84,96,64,116,122,214,164,92,24,42,52},
                    {28,30,34,44,48,54,70,76,84,190,196,204,18,20,24},
                    {222,204,172,196,164,116,168,128,84,92,112,96,238,226,198}};
                int[] th = themes[Math.max(0, Math.min(2, uiWall))];
                c.drawColor(Color.rgb(th[0], th[1], th[2]));
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(Color.rgb(th[3], th[4], th[5]));
                c.drawCircle(getWidth() * 0.88f, getHeight() * 1.02f, getWidth() * 0.46f, p);
                p.setColor(Color.rgb(th[6], th[7], th[8]));
                c.drawCircle(getWidth() * 0.88f, getHeight() * 1.02f, getWidth() * 0.34f, p);
                p.setColor(Color.rgb(th[9], th[10], th[11]));
                c.drawCircle(getWidth() * 0.88f, getHeight() * 1.02f, getWidth() * 0.21f, p);
                p.setColor(Color.rgb(th[12], th[13], th[14]));
                c.drawCircle(getWidth() * 0.04f, getHeight() * -0.12f, getWidth() * 0.30f, p);
                p.setColor(Color.argb(90, 255, 255, 255));
                p.setStrokeWidth(dp(2));
                c.drawCircle(getWidth() * 0.88f, getHeight() * 1.02f, getWidth() * 0.40f, p);
            }
        };
        root.addView(wallpaperView, new FrameLayout.LayoutParams(-1, -1));

        // Desktop icons: free placement anywhere, positions persisted.
        desktopBox = new FrameLayout(this);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(-1, -1);
        dlp.gravity = Gravity.TOP | Gravity.LEFT;
        dlp.bottomMargin = dp(50); // stay clear of the shelf
        View.OnTouchListener desktopMenuTouch = new View.OnTouchListener() {
            float downX, downY; long downAt, lastTapAt; float lastTapX, lastTapY;
            public boolean onTouch(View v, MotionEvent ev) {
                if ((ev.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0
                        && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    lastSecondaryAt = System.currentTimeMillis(); showDesktopMenu(); return true;
                }
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX(); downY = ev.getRawY();
                        downAt = System.currentTimeMillis(); return true;
                    case MotionEvent.ACTION_UP: {
                        float dx = ev.getRawX() - downX, dy = ev.getRawY() - downY;
                        long now = System.currentTimeMillis();
                        if (Math.abs(dy) > dp(80) && Math.abs(dy) > Math.abs(dx) * 1.5f) {
                            runGesture(dy < 0 ? uiGUp : uiGDown); return true;
                        }
                        if (Math.hypot(dx, dy) < dp(12) && now - downAt < 400) {
                            if (now - lastTapAt < 380
                                    && Math.hypot(ev.getRawX() - lastTapX,
                                                  ev.getRawY() - lastTapY) < dp(48)) {
                                lastTapAt = 0; runGesture(uiGDbl);
                            } else {
                                lastTapAt = now; lastTapX = ev.getRawX(); lastTapY = ev.getRawY();
                            }
                        }
                        return true;
                    }
                }
                return false;
            }
        };
        desktopBox.setOnTouchListener(desktopMenuTouch);
        desktopBox.setOnLongClickListener(v -> { lastSecondaryAt = System.currentTimeMillis(); showDesktopMenu(); return true; });
        root.addView(desktopBox, dlp);
        widgetLayer = new FrameLayout(this);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(-1, -1);
        wlp.bottomMargin = dp(50);
        root.addView(widgetLayer, wlp);
        restoreWidgets();
        rebuildDesktop();

        buildDrawer();
        buildTray();
        buildShelf();

        // Stop button (top-right): exits DeskShelf, back to default Samsung UI.
        stopBtn = new TextView(this);
        stopBtn.setText("■  Stop");
        stopBtn.setTextColor(Color.WHITE);
        stopBtn.setTextSize(14);
        stopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        stopBtn.setGravity(Gravity.CENTER);
        stopBtn.setPadding(dp(16), dp(9), dp(16), dp(9));
        stopBtn.setBackground(rounded(Color.argb(220, 176, 48, 48), 20));
        stopBtn.setElevation(dp(10));
        stopBtn.setOnClickListener(v -> stopAndExit());
        FrameLayout.LayoutParams stopLp = new FrameLayout.LayoutParams(-2, -2);
        stopLp.gravity = Gravity.TOP | Gravity.RIGHT;
        stopLp.topMargin = dp(14); stopLp.rightMargin = dp(14);
        stopBtn.setVisibility(uiStop ? View.VISIBLE : View.GONE); // hidden by default
        root.addView(stopBtn, stopLp);

        setContentView(root);
        root.requestFocus();
    }

    private View desktopIcon(final AppEntry e) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(2), dp(4), dp(2), dp(4));
        box.setBackground(rounded(Color.argb(0, 0, 0, 0), 12));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(iconFor(e));
        box.addView(iv, new LinearLayout.LayoutParams(dp(iconDp()), dp(iconDp())));
        TextView tv = new TextView(this);
        tv.setText(e.label);
        tv.setTextColor(labelColor());
        tv.setTextSize(labelSp());
        tv.setVisibility(uiLabelShow ? View.VISIBLE : View.GONE);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(2);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setShadowLayer(4, 0, 1, Color.BLACK);
        box.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        box.setTag(e);
        box.setOnClickListener(v -> { if (e.folder) openFolder(e); else launchApp(e); });
        box.setOnLongClickListener(v -> { if (!menuSuppressed()) showContextMenu(e, "desktop"); return true; });
        attachDrag(box, e, desktopApps, true, this::rebuildDesktop);
        box.setOnHoverListener((v, ev) -> {
            boolean in = ev.getAction() == MotionEvent.ACTION_HOVER_ENTER;
            v.setBackground(rounded(in ? Color.argb(46, 255, 255, 255) : Color.argb(0, 0, 0, 0), 12));
            return false;
        });
        return box;
    }

    private void buildShelf() {
        LinearLayout shelf = new LinearLayout(this); shelfView = shelf;
        shelf.setOrientation(LinearLayout.HORIZONTAL);
        shelf.setGravity(Gravity.CENTER_VERTICAL);
        shelf.setBackgroundColor(shelfColor());
        shelf.setPadding(dp(10), dp(6), dp(10), dp(6));

        // Launcher button (Chromebook circle)
        TextView launcherBtn = new TextView(this);
        launcherBtn.setText("◎");
        launcherBtn.setTextSize(17);
        launcherBtn.setTextColor(Color.WHITE);
        launcherBtn.setGravity(Gravity.CENTER);
        launcherBtn.setBackground(rounded(Color.rgb(52, 58, 64), 22));
        launcherBtn.setOnClickListener(v -> toggleDrawer());
        shelf.addView(launcherBtn, new LinearLayout.LayoutParams(dp(30), dp(30)));

        View spacerL = new View(this);
        shelf.addView(spacerL, new LinearLayout.LayoutParams(0, 1, 1f));
        // Pinned apps on shelf, centred like ChromeOS (user layout, persisted)
        shelfPinsBox = new LinearLayout(this);
        shelfPinsBox.setOrientation(LinearLayout.HORIZONTAL);
        shelfPinsBox.setGravity(Gravity.CENTER_VERTICAL);
        shelf.addView(shelfPinsBox);
        rebuildShelfPins();

        View spacer = new View(this);
        shelf.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // System tray: Wi-Fi + battery (no clock, per Divyam), click opens quick settings
        clockView = new TextView(this);
        clockView.setTextColor(Color.WHITE);
        clockView.setTextSize(12);
        clockView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        clockView.setGravity(Gravity.CENTER);
        clockView.setPadding(dp(16), dp(8), dp(16), dp(8));
        clockView.setBackground(rounded(Color.rgb(52, 58, 64), 18));
        clockView.setOnClickListener(v -> toggleTray());
        clockView.setVisibility(uiTray ? View.VISIBLE : View.GONE);
        shelf.addView(clockView, new LinearLayout.LayoutParams(-2, dp(32)));

        shelf.setVisibility(uiShelfShow ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, dp(shelfHeightDp()));
        slp.gravity = Gravity.BOTTOM;
        root.addView(shelf, slp);
    }

    private void buildDrawer() {
        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackground(rounded(panelColor(), 20));
        drawer.setPadding(dp(28), dp(22), dp(28), dp(22));
        drawer.setVisibility(View.GONE);
        drawer.setElevation(dp(12));

        search = new EditText(this);
        search.setHint("Search apps");
        search.setHintTextColor(Color.rgb(150, 158, 165));
        search.setTextColor(textColor());
        search.setTextSize(17);
        search.setSingleLine(true);
        search.setShowSoftInputOnFocus(false); // hardware keyboard only
        search.setBackground(rounded(buttonColor(), 24));
        search.setPadding(dp(22), dp(12), dp(22), dp(12));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) { filterApps(s.toString()); }
            public void afterTextChanged(Editable s) {}
        });
        search.setVisibility(uiDrawerSearch ? View.VISIBLE : View.GONE);
        drawer.addView(search, new LinearLayout.LayoutParams(-1, dp(52)));

        grid = new GridView(this);
        grid.setNumColumns(drawerCols());
        grid.setVerticalSpacing(dp(10));
        grid.setHorizontalSpacing(dp(10));
        grid.setPadding(0, dp(18), 0, 0);
        grid.setAdapter(new AppAdapter());
        grid.setOnItemClickListener((parent, view, pos, id) -> launchApp(shownApps.get(pos)));
        grid.setOnItemLongClickListener((parent, view, pos, id) -> { if (!menuSuppressed()) showContextMenu(shownApps.get(pos), "drawer"); return true; });
        // Real mouse/touch drag out of the drawer, handled at grid level so
        // GridView scrolling cannot steal the gesture (scrcpy mouse included).
        grid.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY; boolean dragging = false; AppEntry dragEntry = null;
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        downX = ev.getRawX(); downY = ev.getRawY(); dragging = false;
                        int pos = grid.pointToPosition((int) ev.getX(), (int) ev.getY());
                        dragEntry = (pos >= 0 && pos < shownApps.size()) ? shownApps.get(pos) : null;
                        return false; // clicks/long-press still work
                    }
                    case MotionEvent.ACTION_MOVE: {
                        if (dragEntry == null) return false;
                        if (!dragging && DragLogic.isDragStart(
                                ev.getRawX() - downX, ev.getRawY() - downY, dp(14))) {
                            dragging = true;
                            beginDragSuppressMenu(grid);
                            grid.requestDisallowInterceptTouchEvent(true);
                            drawer.setAlpha(0.15f);
                            showDragGhost(dragEntry, ev.getRawX(), ev.getRawY());
                        }
                        if (dragging) { moveDragGhost(ev.getRawX(), ev.getRawY()); return true; }
                        return false;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (dragging && dragEntry != null) {
                            dragging = false;
                            dropDraggedApp(dragEntry, ev.getRawX(), ev.getRawY());
                            dragEntry = null;
                            return true;
                        }
                        dragEntry = null;
                        return false;
                    }
                }
                return false;
            }
        });
        drawer.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));

        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.min(dp(1020), w - dp(56)), Math.min(dp(700), h - dp(96)));
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = dp(72);
        root.addView(drawer, lp);
    }

    private void buildTray() {
        trayPanel = new LinearLayout(this);
        trayPanel.setOrientation(LinearLayout.VERTICAL);
        trayPanel.setBackground(rounded(panelColor(), 20));
        trayPanel.setPadding(dp(20), dp(16), dp(20), dp(16));
        trayPanel.setVisibility(View.GONE);
        trayPanel.setElevation(dp(12));

        TextView title = new TextView(this);
        title.setText("Quick settings");
        title.setTextColor(textColor());
        title.setTextSize(13);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        trayPanel.addView(title);

        trayPanel.addView(trayButton("Wi-Fi settings", Settings.ACTION_WIFI_SETTINGS));
        trayPanel.addView(trayButton("Bluetooth settings", Settings.ACTION_BLUETOOTH_SETTINGS));
        trayPanel.addView(trayButton("Display settings", Settings.ACTION_DISPLAY_SETTINGS));
        trayPanel.addView(trayButton("All settings", Settings.ACTION_SETTINGS));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(300), -2);
        lp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        lp.bottomMargin = dp(72);
        lp.rightMargin = dp(12);
        root.addView(trayPanel, lp);
    }

    private View trayButton(String label, final String action) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(textColor());
        tv.setTextSize(11);
        tv.setPadding(dp(10), dp(3), dp(10), dp(3));
        tv.setBackground(rounded(buttonColor(), 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(3);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(v -> {
            toggleTray();
            try { startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { toast("Could not open " + label); }
        });
        return tv;
    }


    // ---- Layout persistence + editing (Nova-style) ----
    private AppEntry byComponent(String key) {
        int i = key.indexOf('/');
        if (i < 0) return null;
        for (AppEntry e : allApps)
            if (e.pkg.equals(key.substring(0, i)) && e.cls.equals(key.substring(i + 1))) return e;
        return null;
    }
    private void loadLayout() {
        SharedPreferences prefs = getSharedPreferences("deskshelf", MODE_PRIVATE);
        if (!prefs.contains("desktop")) {
            String[][] dpins = {{"com.android.chrome"},{"com.termux"},
                {"com.sec.android.app.myfiles","com.google.android.apps.nbu.files"},{"com.android.settings"}};
            for (String[] pin : dpins) { AppEntry e = findApp(pin); if (e != null) desktopApps.add(e); }
            String[][] spins = {{"com.android.chrome"},{"com.termux"},
                {"com.sec.android.app.myfiles","com.google.android.apps.nbu.files"},
                {"com.sec.android.gallery3d","com.google.android.apps.photos"},{"com.android.settings"}};
            for (String[] pin : spins) { AppEntry e = findApp(pin); if (e != null) shelfApps.add(e); }
            saveLayout();
            return;
        }
        for (String k : prefs.getString("desktop", "").split("\n")) {
            k = k.trim(); if (k.isEmpty()) continue;
            int px = -1, py = -1;
            int bar = k.lastIndexOf('|');
            if (bar > 0) {
                try { String[] xy = k.substring(bar + 1).split(",");
                    px = Integer.parseInt(xy[0]); py = Integer.parseInt(xy[1]); } catch (Exception ignored) {}
                k = k.substring(0, bar);
            }
            AppEntry entry = null;
            if (k.startsWith("folder/")) entry = makeFolder(k.substring(7));
            else {
                boolean sc = k.endsWith("#shortcut");
                AppEntry base = byComponent(sc ? k.substring(0, k.length() - 9) : k);
                if (base != null) entry = sc ? makeShortcut(base) : base;
            }
            if (entry != null) { entry.x = px; entry.y = py; desktopApps.add(entry); }
        }
        for (String k : prefs.getString("shelf", "").split("\n")) {
            AppEntry e = byComponent(k.trim()); if (e != null) shelfApps.add(e);
        }
    }
    private void saveLayout() {
        StringBuilder d = new StringBuilder(), sh = new StringBuilder();
        for (AppEntry e : desktopApps) {
            d.append(e.folder ? "folder/" + e.label : e.pkg + "/" + e.cls + (e.shortcut ? "#shortcut" : ""))
             .append('|').append(e.x).append(',').append(e.y).append('\n');
        }
        for (AppEntry e : shelfApps) sh.append(e.pkg).append('/').append(e.cls).append('\n');
        getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                .putString("desktop", d.toString()).putString("shelf", sh.toString()).apply();
    }
    private boolean overlaps(AppEntry self, int x, int y) {
        int w = dp(cellW()), h = dp(cellH());
        for (AppEntry o : desktopApps) {
            if (o == self || o.x < 0) continue;
            if (x < o.x + w - dp(6) && x + w - dp(6) > o.x
                    && y < o.y + h - dp(6) && y + h - dp(6) > o.y) return true;
        }
        return false;
    }
    /** Exact spot if free; otherwise nearest free spot (grid scan by distance). */
    private int[] nearestFree(AppEntry self, int wantX, int wantY) {
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels - dp(50);
        int maxX = Math.max(0, sw - dp(cellW())), maxY = Math.max(0, sh - dp(cellH()));
        int cx = Math.max(0, Math.min(maxX, wantX)), cy = Math.max(0, Math.min(maxY, wantY));
        if (!overlaps(self, cx, cy)) return new int[]{cx, cy};
        int bestX = cx, bestY = cy; double bestD = Double.MAX_VALUE;
        for (int gy = dp(10); gy <= maxY; gy += dp(cellH()))
            for (int gx = dp(10); gx <= maxX; gx += dp(cellW())) {
                if (overlaps(self, gx, gy)) continue;
                double d = Math.hypot(gx - cx, gy - cy);
                if (d < bestD) { bestD = d; bestX = gx; bestY = gy; }
            }
        return new int[]{bestX, bestY};
    }
    private void placeFree(AppEntry e, int wantX, int wantY) {
        if (!uiFree) { // snap to the icon grid
            wantX = dp(10) + Math.round((wantX - dp(10)) / (float) dp(cellW())) * dp(cellW());
            wantY = dp(10) + Math.round((wantY - dp(10)) / (float) dp(cellH())) * dp(cellH());
        }
        int[] pos = nearestFree(e, wantX, wantY);
        e.x = pos[0]; e.y = pos[1];
    }
    private void rebuildDesktop() {
        if (desktopBox == null) return;
        desktopBox.removeAllViews();
        int avail = getResources().getDisplayMetrics().widthPixels - dp(20);
        desktopCols = uiCols > 0 ? uiCols : Math.max(1, avail / dp(cellW()));
        for (int i = 0; i < desktopApps.size(); i++) {
            AppEntry e = desktopApps.get(i);
            if (e.x < 0 || e.y < 0) placeFree(e, dp(10), dp(10));
            else {
                // Cells grew for full labels: nudge later icons off earlier ones.
                for (int j = 0; j < i; j++) {
                    AppEntry o = desktopApps.get(j);
                    if (e.x < o.x + dp(cellW()) - dp(6) && e.x + dp(cellW()) - dp(6) > o.x
                            && e.y < o.y + dp(cellH()) - dp(6)
                            && e.y + dp(cellH()) - dp(6) > o.y) {
                        placeFree(e, e.x, e.y); break;
                    }
                }
            }
        }
        for (AppEntry e : desktopApps) {
            View icon = desktopIcon(e);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(cellW()), dp(cellH()));
            lp.leftMargin = e.x; lp.topMargin = e.y;
            desktopBox.addView(icon, lp);
        }
        if (desktopApps.isEmpty()) {
            TextView hint = new TextView(this);
            hint.setText("Drag an app from the drawer here, or long-press it for Add to desktop");
            hint.setTextColor(Color.argb(200, 255, 255, 255));
            hint.setTextSize(13);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
            lp.leftMargin = dp(18); lp.topMargin = dp(18);
            desktopBox.addView(hint, lp);
        }
    }
    private void rebuildShelfPins() {
        if (shelfPinsBox == null) return;
        shelfPinsBox.removeAllViews();
        for (final AppEntry e : shelfApps) {
            ImageView iv = new ImageView(this);
            iv.setLayoutParams(new LinearLayout.LayoutParams(dp(iconDp() + 4), dp(iconDp() + 4)));
            iv.setImageDrawable(iconFor(e));
            iv.setPadding(dp(4), dp(4), dp(4), dp(4));
            iv.setBackground(rounded(Color.argb(0, 0, 0, 0), 12));
            iv.setOnClickListener(v -> launchApp(e));
            iv.setOnLongClickListener(v -> { if (!menuSuppressed()) showContextMenu(e, "shelf"); return true; });
            attachDrag(iv, e, shelfApps, false, this::rebuildShelfPins);
            iv.setOnHoverListener((v, ev) -> {
                boolean in = ev.getAction() == MotionEvent.ACTION_HOVER_ENTER;
                v.setBackground(rounded(in ? Color.argb(56, 255, 255, 255) : Color.argb(0, 0, 0, 0), 12));
                if (motionEnabled()) v.animate().scaleX(in ? 1.12f : 1f).scaleY(in ? 1.12f : 1f).setDuration(120).start();
                return false;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(iconDp() + 12), dp(iconDp() + 12));
            lp.leftMargin = dp(4);
            shelfPinsBox.addView(iv, lp);
        }
    }
    /** Press-and-drag to rearrange; right-click opens the context menu. */
    private void attachDrag(final View v, final AppEntry e, final List<AppEntry> list,
                            final boolean vertical, final Runnable rebuild) {
        v.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY; boolean dragging = false; int startX, startY;
            public boolean onTouch(View view, MotionEvent ev) {
                if ((ev.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0
                        && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    lastSecondaryAt = System.currentTimeMillis();
                    showContextMenu(e, vertical ? "desktop" : "shelf");
                    return true;
                }
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = ev.getRawX(); downY = ev.getRawY(); dragging = false;
                        startX = e.x; startY = e.y;
                        if (view.getParent() != null)
                            view.getParent().requestDisallowInterceptTouchEvent(true);
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - downX, dy = ev.getRawY() - downY;
                        if (!dragging && DragLogic.isDragStart(dx, dy, dp(14))) {
                            dragging = true;
                            beginDragSuppressMenu(view);
                            showRemoveHint(vertical);
                            view.setAlpha(0.65f);
                            if (motionEnabled()) view.animate().scaleX(1.08f).scaleY(1.08f).setDuration(120).start();
                        }
                        if (dragging) {
                            if (vertical) {
                                // Free placement: icon follows the pointer exactly.
                                view.setTranslationX(dx); view.setTranslationY(dy);
                                view.setElevation(dp(18));
                                highlightFolderTarget(folderTargetAt(e,
                                        startX + dx + dp(cellW()) / 2f,
                                        startY + dy + dp(cellH()) / 2f));
                            } else {
                                int idx = list.indexOf(e);
                                int target = Math.max(0, Math.min(list.size() - 1,
                                        idx + Math.round(dx / dp(iconDp() + 16))));
                                if (target != idx) {
                                    list.remove(idx); list.add(target, e);
                                    downX = ev.getRawX(); downY = ev.getRawY();
                                    saveLayout(); rebuild.run();
                                }
                            }
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.setAlpha(1f);
                        if (motionEnabled()) view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        boolean was = dragging; dragging = false;
                        hideRemoveHint(); highlightFolderTarget(null);
                        view.setTranslationX(0); view.setTranslationY(0); view.setElevation(0);
                        AppEntry folderTarget = null;
                        if (was && vertical && ev.getActionMasked() == MotionEvent.ACTION_UP)
                            folderTarget = folderTargetAt(e,
                                    startX + (ev.getRawX() - downX) + dp(cellW()) / 2f,
                                    startY + (ev.getRawY() - downY) + dp(cellH()) / 2f);
                        if (folderTarget != null) {
                            // Onto another icon: make/join a folder, never remove.
                            dropOntoIcon(folderTarget, e, true);
                        } else if (was && vertical && ev.getActionMasked() == MotionEvent.ACTION_UP
                                && !DragLogic.isRemoveDrop(ev.getRawY(), dp(96))) {
                            placeFree(e, startX + Math.round(ev.getRawX() - downX),
                                    startY + Math.round(ev.getRawY() - downY));
                            saveLayout(); rebuild.run();
                        }
                        if (folderTarget == null && was && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                            int h = getResources().getDisplayMetrics().heightPixels;
                            boolean remove = vertical
                                    ? DragLogic.isRemoveDrop(ev.getRawY(), dp(96))
                                    : DragLogic.isUnpinDrop(ev.getRawY(), h, dp(96));
                            if (remove && list.remove(e)) {
                                saveLayout(); rebuild.run();
                                toast(e.label + (vertical ? " removed from desktop" : " unpinned from shelf"));
                            }
                        }
                        return was;
                }
                return false;
            }
        });
    }
    private void showRemoveHint(boolean desktop) {
        hideRemoveHint();
        removeHint = new TextView(this);
        removeHint.setText(desktop ? "Drop here to remove from desktop"
                                   : "Drag up and release to unpin from shelf");
        removeHint.setTextColor(Color.WHITE);
        removeHint.setTextSize(14);
        removeHint.setTypeface(Typeface.DEFAULT_BOLD);
        removeHint.setGravity(Gravity.CENTER);
        removeHint.setPadding(dp(22), dp(12), dp(22), dp(12));
        removeHint.setBackground(rounded(Color.argb(225, 176, 48, 48), 22));
        removeHint.setElevation(dp(20));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(16);
        root.addView(removeHint, lp);
    }
    private void hideRemoveHint() {
        if (removeHint != null) { root.removeView(removeHint); removeHint = null; }
    }
    private void showDragGhost(AppEntry e, float x, float y) {
        hideDragGhost();
        dragGhost = new ImageView(this);
        dragGhost.setImageDrawable(iconFor(e));
        dragGhost.setAlpha(0.85f);
        dragGhost.setElevation(dp(24));
        root.addView(dragGhost, new FrameLayout.LayoutParams(dp(28), dp(28)));
        moveDragGhost(x, y);
    }
    private void moveDragGhost(float x, float y) {
        if (dragGhost == null) return;
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        dragGhost.setX(x - loc[0] - dp(14));
        dragGhost.setY(y - loc[1] - dp(14));
    }
    private void hideDragGhost() {
        if (dragGhost != null) { root.removeView(dragGhost); dragGhost = null; }
    }

    /** Desktop icon whose cell contains the drop centre, or null. */
    private AppEntry folderTargetAt(AppEntry self, float cx, float cy) {
        for (AppEntry o : desktopApps) {
            if (o == self || o.x < 0) continue;
            if (DragLogic.isOnIcon(cx, cy, o.x, o.y, dp(cellW()), dp(cellH()))) return o;
        }
        return null;
    }
    private void highlightFolderTarget(AppEntry target) {
        if (desktopBox == null) return;
        for (int i = 0; i < desktopBox.getChildCount(); i++) {
            View child = desktopBox.getChildAt(i);
            boolean on = child.getTag() == target;
            child.setBackground(rounded(on ? Color.argb(90, 255, 214, 120)
                                           : Color.argb(0, 0, 0, 0), 12));
            if (motionEnabled()) child.animate().scaleX(on ? 1.18f : 1f)
                    .scaleY(on ? 1.18f : 1f).setDuration(110).start();
        }
    }
    /** Put an entry's app(s) into a folder (merging if it is itself a folder). */
    private void putIntoFolder(AppEntry folder, AppEntry e) {
        if (e.folder) {
            String cur = getSharedPreferences("deskshelf", MODE_PRIVATE)
                    .getString("folder_" + e.label, "");
            for (String k : cur.split("\n")) {
                AppEntry inner = byComponent(k.trim());
                if (inner != null) addToFolder(folder, inner);
            }
        } else addToFolder(folder, e);
    }
    /**
     * Drag onto another desktop icon: create a folder with both, or add to
     * that folder. Never removes the dragged app from the home screen.
     */
    private void dropOntoIcon(AppEntry target, AppEntry dragged, boolean draggedOnDesktop) {
        if (target.folder) {
            putIntoFolder(target, dragged);
            if (draggedOnDesktop) desktopApps.remove(dragged);
            saveLayout(); rebuildDesktop();
            toast(dragged.label + " added to " + target.label);
            return;
        }
        String name = "Folder"; int n = 2;
        java.util.Set<String> names = new java.util.HashSet<>();
        for (AppEntry e : desktopApps) names.add(e.label);
        while (names.contains(name)) name = "Folder (" + (n++) + ")";
        AppEntry folder = makeFolder(name);
        folder.x = target.x; folder.y = target.y;
        putIntoFolder(folder, target);
        putIntoFolder(folder, dragged);
        desktopApps.remove(target);
        if (draggedOnDesktop) desktopApps.remove(dragged);
        desktopApps.add(folder);
        saveLayout(); rebuildDesktop();
        toast(name + " created with " + target.label + " and " + dragged.label);
    }
    /** Drop from drawer: onto the shelf pins it, anywhere else adds to desktop. */
    private void dropDraggedApp(AppEntry e, float rawX, float rawY) {
        suppressMenuUntil = System.currentTimeMillis() + 1200;
        hideContextMenu();
        hideDragGhost();
        drawer.setAlpha(1f);
        if (drawerOpen) toggleDrawer();
        int h = getResources().getDisplayMetrics().heightPixels;
        if (DragLogic.dropZone(rawY, h, dp(72)) == 1) {
            if (!shelfApps.contains(e)) {
                shelfApps.add(e); saveLayout(); rebuildShelfPins();
                toast(e.label + " pinned to shelf");
            } else toast(e.label + " already on shelf");
        } else {
            int[] dloc = new int[2]; desktopBox.getLocationOnScreen(dloc);
            AppEntry target = folderTargetAt(e, rawX - dloc[0], rawY - dloc[1]);
            if (target != null) {
                dropOntoIcon(target, e, desktopApps.contains(e));
            } else if (!desktopApps.contains(e)) {
                int[] loc = new int[2]; desktopBox.getLocationOnScreen(loc);
                desktopApps.add(e);
                placeFree(e, Math.round(rawX - loc[0] - dp(cellW()) / 2f),
                        Math.round(rawY - loc[1] - dp(cellH()) / 2f));
                saveLayout(); rebuildDesktop();
                toast(e.label + " added to desktop");
            } else toast(e.label + " already on desktop");
        }
    }
    private boolean menuSuppressed() { return System.currentTimeMillis() < suppressMenuUntil; }
    private void beginDragSuppressMenu(View v) {
        suppressMenuUntil = System.currentTimeMillis() + 1200;
        hideContextMenu();
        if (v != null) v.cancelLongPress();
    }
    private void addMenuScrim() {
        removeMenuScrim();
        menuScrim = new View(this);
        menuScrim.setBackgroundColor(Color.argb(60, 0, 0, 0));
        menuScrim.setElevation(48); // below menu panel (64), above drawer
        menuScrim.setOnClickListener(v -> hideContextMenu());
        menuScrim.setOnTouchListener((v, ev) -> {
            if ((ev.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0
                    && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                lastSecondaryAt = System.currentTimeMillis(); hideContextMenu(); }
            return false;
        });
        root.addView(menuScrim, new FrameLayout.LayoutParams(-1, -1));
    }
    private void removeMenuScrim() {
        if (menuScrim != null) { root.removeView(menuScrim); menuScrim = null; }
    }
    private void showContextMenu(final AppEntry e, String source) {
        if (menuSuppressed()) return;
        hideContextMenu();
        contextPanel = new LinearLayout(this);
        contextPanel.setOrientation(LinearLayout.VERTICAL);
        contextPanel.setBackground(rounded(panelColor(), 4));
        contextPanel.setPadding(8, 6, 8, 8);
        contextPanel.setElevation(64); // above scrim (48): rows receive clicks
        TextView title = new TextView(this);
        title.setText(e.label);
        title.setTextColor(textColor());
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        contextPanel.addView(title);
        boolean onDesktop = desktopApps.contains(e);
        boolean onShelf = shelfApps.contains(e);
        if (!onDesktop) contextPanel.addView(menuButton("Add to desktop", () -> {
            desktopApps.add(e); saveLayout(); rebuildDesktop(); toast(e.label + " added to desktop");
        }));
        if (onDesktop) contextPanel.addView(menuButton("Remove from desktop", () -> {
            desktopApps.remove(e); saveLayout(); rebuildDesktop(); toast(e.label + " removed from desktop");
        }));
        if (!onShelf) contextPanel.addView(menuButton("Pin to shelf", () -> {
            shelfApps.add(e); saveLayout(); rebuildShelfPins(); toast(e.label + " pinned to shelf");
        }));
        if (onShelf) contextPanel.addView(menuButton("Unpin from shelf", () -> {
            shelfApps.remove(e); saveLayout(); rebuildShelfPins(); toast(e.label + " unpinned from shelf");
        }));
        if (e.folder) {
            contextPanel.addView(menuButton("Open folder", () -> openFolder(e)));
        } else {
            contextPanel.addView(menuButton("Add shortcut to desktop", () -> {
                desktopApps.add(makeShortcut(e)); saveLayout(); rebuildDesktop();
                toast(e.label + " shortcut added to desktop");
            }));
            for (AppEntry f : desktopApps) if (f.folder) {
                final AppEntry folder = f;
                contextPanel.addView(menuButton("Add to folder: " + folder.label, () -> {
                    addToFolder(folder, e); toast(e.label + " added to " + folder.label);
                }));
            }
            String[] styles = {"Original", "Rounded", "Circle", "Mono"};
            contextPanel.addView(menuButton("Change icon: " + styles[iconStyleFor(e)], () -> {
                int next = (iconStyleFor(e) + 1) % 4;
                getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                        .putInt("iconstyle_" + e.pkg + "/" + e.cls, next).apply();
                rebuildDesktop(); rebuildShelfPins();
                if (grid != null) ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
                toast(e.label + " icon: " + styles[next]);
            }));
            contextPanel.addView(menuButton("Choose icon from pack", () -> showPackIconPicker(e)));
            contextPanel.addView(menuButton("Choose photo as icon", () -> {
                pendingIconEntry = e;
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try { startActivityForResult(pick, 44); }
                catch (Exception ex) { toast("No image picker available"); }
            }));
            contextPanel.addView(menuButton("Reset icon", () -> {
                getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                        .remove("iconphoto_" + e.pkg + "/" + e.cls)
                        .remove("iconpackdraw_" + e.pkg + "/" + e.cls).apply();
                refreshIcons(); toast(e.label + " icon reset");
            }));
            contextPanel.addView(menuButton("Launch", () -> launchApp(e)));
        }
        contextPanel.addView(menuButton("Cancel", () -> {}));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(280, -2); // px, density-independent
        lp.gravity = Gravity.CENTER;
        addMenuScrim();
        root.addView(contextPanel, lp);
        contextPanel.bringToFront();
        if (motionEnabled()) {
            contextPanel.setAlpha(0f); contextPanel.setScaleX(0.94f); contextPanel.setScaleY(0.94f);
            contextPanel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }
    private View menuButton(String label, final Runnable action) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(textColor());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13);
        tv.setPadding(10, 6, 10, 6); // ~28px rows on the 1920x1080 virtual display
        tv.setBackground(rounded(buttonColor(), 3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = 3;
        tv.setLayoutParams(lp);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setOnHoverListener((v, ev) -> {
            boolean in = ev.getAction() == MotionEvent.ACTION_HOVER_ENTER;
            v.setBackground(rounded(in ? Color.argb(80, 140, 140, 140) : buttonColor(), 3));
            return false;
        });
        tv.setOnClickListener(v -> { hideContextMenu(); action.run(); });
        return tv;
    }
    private void hideContextMenu() {
        if (contextPanel != null) { root.removeView(contextPanel); contextPanel = null; }
        removeMenuScrim();
    }


    private Drawable folderPreviewIcon(AppEntry folder) {
        if (!uiFolderPreview) return folderIcon();
        String cur = getSharedPreferences("deskshelf", MODE_PRIVATE)
                .getString("folder_" + folder.label, "");
        List<AppEntry> kids = new ArrayList<>();
        for (String k : cur.split("\n")) {
            AppEntry e = byComponent(k.trim());
            if (e != null && kids.size() < 4) kids.add(e);
        }
        if (kids.isEmpty()) return folderIcon();
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b); Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.rgb(226, 178, 88)); c.drawRoundRect(4, 18, 92, 88, 10, 10, p);
        int[][] pos = {{10, 26}, {50, 26}, {10, 58}, {50, 58}};
        for (int i = 0; i < kids.size(); i++) {
            Drawable d = baseIcon(kids.get(i));
            if (d == null) continue;
            d = d.getConstantState() != null ? d.getConstantState().newDrawable() : d;
            d.setBounds(pos[i][0], pos[i][1], pos[i][0] + 34, pos[i][1] + 28);
            d.draw(c);
        }
        return new BitmapDrawable(getResources(), b);
    }
    private Drawable folderIcon() {
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b); Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.rgb(196, 148, 64)); c.drawRoundRect(6, 22, 52, 40, 6, 6, p);
        p.setColor(Color.rgb(226, 178, 88)); c.drawRoundRect(6, 34, 90, 84, 8, 8, p);
        p.setColor(Color.rgb(242, 202, 120)); c.drawRoundRect(6, 34, 90, 48, 8, 8, p);
        return new BitmapDrawable(getResources(), b);
    }
    private AppEntry makeFolder(String name) {
        AppEntry e = new AppEntry(); e.label = name; e.pkg = "folder"; e.cls = name;
        e.folder = true; e.icon = folderIcon(); return e;
    }
    private AppEntry makeShortcut(AppEntry base) {
        AppEntry e = new AppEntry(); e.label = base.label + " - Shortcut";
        e.pkg = base.pkg; e.cls = base.cls; e.icon = base.icon; e.shortcut = true; return e;
    }
    private void addToFolder(AppEntry folder, AppEntry e) {
        SharedPreferences pr = getSharedPreferences("deskshelf", MODE_PRIVATE);
        String cur = pr.getString("folder_" + folder.label, "");
        String key = e.pkg + "/" + e.cls;
        if (!cur.contains(key)) pr.edit().putString("folder_" + folder.label, cur + key + "\n").apply();
    }
    private LinearLayout showPanel(String title) { return showPanel(title, false); }
    private LinearLayout showPanel(String title, boolean scrollable) {
        hideContextMenu();
        panelScrollable = scrollable;
        contextPanel = new LinearLayout(this);
        contextPanel.setOrientation(LinearLayout.VERTICAL);
        contextPanel.setBackground(rounded(panelColor(), 4));
        contextPanel.setPadding(8, 6, 8, 8);
        contextPanel.setElevation(64); // above scrim (48): rows receive clicks
        TextView t = new TextView(this); t.setText(title); t.setTextColor(textColor());
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD); contextPanel.addView(t);
        LinearLayout inner = new LinearLayout(this); inner.setOrientation(LinearLayout.VERTICAL);
        if (scrollable) {
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.addView(inner);
            contextPanel.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        } else {
            // Menus/settings: every option visible at once, no scrolling.
            contextPanel.addView(inner, new LinearLayout.LayoutParams(-1, -2));
        }
        return inner;
    }
    private void finishPanel() {
        int h = getResources().getDisplayMetrics().heightPixels;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(280,
                panelScrollable ? Math.min(640, h - 80) : -2); // px
        lp.gravity = Gravity.CENTER; addMenuScrim(); root.addView(contextPanel, lp);
        contextPanel.bringToFront();
        if (motionEnabled()) { contextPanel.setAlpha(0f);
            contextPanel.animate().alpha(1f).setDuration(150).start(); }
    }
    private void openFolder(AppEntry folder) {
        LinearLayout inner = showPanel(folder.label, true);
        String cur = getSharedPreferences("deskshelf", MODE_PRIVATE)
                .getString("folder_" + folder.label, "");
        boolean any = false;
        List<AppEntry> kids = new ArrayList<>();
        for (String k : cur.split("\n")) {
            AppEntry e = byComponent(k.trim()); if (e == null) continue; any = true;
            kids.add(e);
        }
        if (uiFolderGrid) {
            LinearLayout row = null;
            for (int i = 0; i < kids.size(); i++) {
                if (i % 4 == 0) { row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL); inner.addView(row); }
                final AppEntry e = kids.get(i);
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER); cell.setPadding(4, 4, 4, 4);
                ImageView iv = new ImageView(this); iv.setImageDrawable(iconFor(e));
                cell.addView(iv, new LinearLayout.LayoutParams(36, 36));
                TextView tv = new TextView(this); tv.setText(e.label);
                tv.setTextColor(textColor());
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 11);
                tv.setGravity(Gravity.CENTER); tv.setMaxLines(2);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                cell.addView(tv, new LinearLayout.LayoutParams(62, -2));
                cell.setOnClickListener(v -> { hideContextMenu(); launchApp(e); });
                row.addView(cell);
            }
        } else {
            for (AppEntry e : kids) inner.addView(menuButton(e.label, () -> launchApp(e)));
        }
        if (!any) {
            TextView tv = new TextView(this);
            tv.setText("Empty folder. Right-click any app and choose Add to folder: " + folder.label);
            tv.setTextColor(Color.rgb(200, 206, 212));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13);
            tv.setPadding(10, 6, 10, 6); inner.addView(tv);
        }
        inner.addView(menuButton("Close", () -> {}));
        finishPanel();
    }
    /** Windows-style right-click menu on empty desktop. */
    private void showDesktopMenu() {
        if (menuSuppressed()) return;
        LinearLayout inner = showPanel("Desktop");
        String[] sizes = {"Small icons", "Medium icons", "Large icons"};
        for (int i = 0; i < 3; i++) {
            final int v = i;
            inner.addView(menuButton("View: " + sizes[i] + (uiIcon == i ? "  ✓" : ""), () -> {
                uiIcon = v; applySettings(); toast(sizes[v]);
            }));
        }
        inner.addView(menuButton("Sort by name (A to Z)", () -> sortDesktop(true)));
        inner.addView(menuButton("Sort by name (Z to A)", () -> sortDesktop(false)));
        inner.addView(menuButton("Refresh", () -> {
            loadApps(); filterApps(""); rebuildDesktop(); rebuildShelfPins(); toast("Refreshed");
        }));
        inner.addView(menuButton("New folder", () -> {
            String name = "New folder"; int n = 2;
            java.util.Set<String> names = new java.util.HashSet<>();
            for (AppEntry e : desktopApps) names.add(e.label);
            while (names.contains(name)) name = "New folder (" + (n++) + ")";
            desktopApps.add(makeFolder(name)); saveLayout(); rebuildDesktop(); toast(name + " created");
        }));
        inner.addView(menuButton("New shortcut", () -> {
            if (!drawerOpen) toggleDrawer();
            toast("Right-click an app, then Add shortcut to desktop");
        }));
        inner.addView(menuButton("Display settings", () -> {
            try { startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { toast("Could not open display settings"); }
        }));
        inner.addView(menuButton("Personalize", this::showUiSettings));
        inner.addView(menuButton("UI Settings", this::showUiSettings));
        inner.addView(menuButton("Stop DeskShelf", this::stopAndExit));
        finishPanel();
    }
    private void sortDesktop(boolean az) {
        Collections.sort(desktopApps, (a, b) -> az
                ? a.label.compareToIgnoreCase(b.label) : b.label.compareToIgnoreCase(a.label));
        int cols = Math.max(1, desktopCols);
        int sh = getResources().getDisplayMetrics().heightPixels;
        int stepY = uiRows > 0 ? Math.max(dp(cellH()), (sh - dp(70)) / uiRows) : dp(cellH());
        for (int i = 0; i < desktopApps.size(); i++) {
            desktopApps.get(i).x = dp(10) + (i % cols) * dp(cellW());
            desktopApps.get(i).y = dp(10) + (i / cols) * stepY;
        }
        saveLayout(); rebuildDesktop();
    }
    // ---- Nova-style settings screens (all functional, persisted, compact px) ----
    private View backRow(Runnable back) { return menuButton("< Back", back); }
    private void showUiSettings() {
        LinearLayout inner = showPanel("DeskShelf Settings");
        inner.addView(menuButton("Home screen", this::showHomeSettings));
        inner.addView(menuButton("App drawer", this::showDrawerSettings));
        inner.addView(menuButton("Dock / shelf", this::showDockSettings));
        inner.addView(menuButton("Folders", this::showFolderSettings));
        inner.addView(menuButton("Look & feel", this::showLookSettings));
        inner.addView(menuButton("Gestures & inputs", this::showGestureSettings));
        inner.addView(menuButton("Search", this::showSearchSettings));
        inner.addView(menuButton("Backup & restore", this::showBackupSettings));
        inner.addView(menuButton("Advanced", this::showAdvancedSettings));
        inner.addView(menuButton("Close", () -> {}));
        finishPanel();
    }
    private void showHomeSettings() {
        LinearLayout inner = showPanel("Home screen");
        String[] sizes = {"Small (Windows)", "Medium", "Large"};
        inner.addView(menuButton("Icon size: " + sizes[uiIcon], () -> {
            uiIcon = (uiIcon + 1) % 3; applySettings(); showHomeSettings();
        }));
        inner.addView(menuButton("Grid columns: " + (uiCols == 0 ? "Auto" : uiCols), () -> {
            uiCols = uiCols == 0 ? 8 : uiCols == 8 ? 12 : uiCols == 12 ? 16 : 0;
            applySettings(); showHomeSettings();
        }));
        inner.addView(menuButton("Grid rows: " + (uiRows == 0 ? "Auto" : uiRows), () -> {
            uiRows = uiRows == 0 ? 4 : uiRows == 4 ? 5 : uiRows == 5 ? 6 : 0;
            applySettings(); showHomeSettings();
        }));
        String[] ls = {"Small", "Normal", "Large"};
        inner.addView(menuButton("Label size: " + ls[uiLabelSize], () -> {
            uiLabelSize = (uiLabelSize + 1) % 3; applySettings(); showHomeSettings();
        }));
        inner.addView(menuButton("Show labels: " + (uiLabelShow ? "On" : "Off"), () -> {
            uiLabelShow = !uiLabelShow; applySettings(); showHomeSettings();
        }));
        inner.addView(menuButton("Free placement: " + (uiFree ? "On (anywhere)"
                : "Off (snap to grid)"), () -> {
            uiFree = !uiFree; applySettings(); showHomeSettings();
        }));
        inner.addView(menuButton("Widgets: add widget", this::addWidgetFlow));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showDrawerSettings() {
        LinearLayout inner = showPanel("App drawer");
        inner.addView(menuButton("Columns: " + (uiDrawerCols == 0 ? "Auto" : uiDrawerCols), () -> {
            uiDrawerCols = uiDrawerCols == 0 ? 6 : uiDrawerCols == 6 ? 8
                    : uiDrawerCols == 8 ? 10 : 0;
            applySettings(); showDrawerSettings();
        }));
        String[] sizes = {"Small", "Medium", "Large"};
        inner.addView(menuButton("Icon size: " + sizes[uiDrawerIcon], () -> {
            uiDrawerIcon = (uiDrawerIcon + 1) % 3; applySettings(); showDrawerSettings();
        }));
        String[] ls = {"Small", "Normal", "Large"};
        inner.addView(menuButton("Label size: " + ls[uiLabelSize], () -> {
            uiLabelSize = (uiLabelSize + 1) % 3; applySettings(); showDrawerSettings();
        }));
        inner.addView(menuButton("Show labels: " + (uiLabelShow ? "On" : "Off"), () -> {
            uiLabelShow = !uiLabelShow; applySettings(); showDrawerSettings();
        }));
        inner.addView(menuButton("Layout: " + (uiDrawerList ? "List" : "Grid"), () -> {
            uiDrawerList = !uiDrawerList; applySettings(); showDrawerSettings();
        }));
        inner.addView(menuButton("Search bar: " + (uiDrawerSearch ? "On" : "Off"), () -> {
            uiDrawerSearch = !uiDrawerSearch; applySettings(); showDrawerSettings();
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showDockSettings() {
        LinearLayout inner = showPanel("Dock / shelf");
        inner.addView(menuButton("Show shelf: " + (uiShelfShow ? "On" : "Off"), () -> {
            uiShelfShow = !uiShelfShow; applySettings(); showDockSettings();
        }));
        String[] hs = {"Compact", "Normal", "Tall"};
        inner.addView(menuButton("Shelf height: " + hs[uiShelfH], () -> {
            uiShelfH = (uiShelfH + 1) % 3; applySettings(); showDockSettings();
        }));
        inner.addView(menuButton("Tray (Wi-Fi/battery): " + (uiTray ? "On" : "Off"), () -> {
            uiTray = !uiTray; applySettings(); showDockSettings();
        }));
        inner.addView(menuButton("Pinned icons: " + shelfApps.size() + " (tap to clear)", () -> {
            shelfApps.clear(); saveLayout(); rebuildShelfPins(); showDockSettings();
            toast("Shelf pins cleared");
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showFolderSettings() {
        LinearLayout inner = showPanel("Folders");
        inner.addView(menuButton("Folder preview icons: "
                + (uiFolderPreview ? "On" : "Off"), () -> {
            uiFolderPreview = !uiFolderPreview; applySettings(); showFolderSettings();
        }));
        inner.addView(menuButton("Open style: " + (uiFolderGrid ? "Grid" : "List"), () -> {
            uiFolderGrid = !uiFolderGrid; applySettings(); showFolderSettings();
        }));
        String[] sizes = {"Small (Windows)", "Medium", "Large"};
        inner.addView(menuButton("Folder icon size: " + sizes[uiIcon], () -> {
            uiIcon = (uiIcon + 1) % 3; applySettings(); showFolderSettings();
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showLookSettings() {
        LinearLayout inner = showPanel("Look & feel");
        String[] themes = {"Teal", "Graphite", "Sand", "Midnight"};
        inner.addView(menuButton("Theme: " + themes[uiTheme], () -> {
            uiTheme = (uiTheme + 1) % 4;
            if (uiWall < 3) uiWall = uiTheme == 3 ? 0 : uiTheme;
            applySettings(); showLookSettings();
        }));
        String[] walls = {"Teal arcs", "Graphite", "Sand", "Custom image"};
        inner.addView(menuButton("Wallpaper: " + walls[Math.min(3, uiWall)], () -> {
            boolean hasCustom = !getSharedPreferences("deskshelf", MODE_PRIVATE)
                    .getString("wall_uri", "").isEmpty();
            uiWall = (uiWall + 1) % (hasCustom ? 4 : 3);
            applySettings(); showLookSettings();
        }));
        inner.addView(menuButton("Wallpaper image: pick from device", () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
            try { startActivityForResult(pick, 41); }
            catch (Exception e) { toast("No image picker available"); }
        }));
        inner.addView(menuButton("Icon pack: " + iconPackLabel(), () -> {
            List<String[]> packs = installedIconPacks();
            if (packs.isEmpty()) { toast("No icon packs installed"); return; }
            int idx = -1;
            for (int i = 0; i < packs.size(); i++)
                if (packs.get(i)[0].equals(uiIconPack)) idx = i;
            uiIconPack = idx + 1 < packs.size() ? packs.get(idx + 1)[0] : "";
            packMapFor = null; applySettings(); refreshIcons(); showLookSettings();
            toast("Icon pack: " + iconPackLabel());
        }));
        String[] styles = {"Original", "Rounded", "Circle", "Mono"};
        inner.addView(menuButton("App icon style: " + styles[uiIconStyle], () -> {
            uiIconStyle = (uiIconStyle + 1) % 4; applySettings(); showLookSettings();
        }));
        inner.addView(menuButton("Custom/photo icons: right-click any app", () -> {
            toast("Right-click an app: Choose icon from pack / Choose photo as icon");
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showGestureSettings() {
        LinearLayout inner = showPanel("Gestures & inputs");
        inner.addView(menuButton("Double-click desktop: " + GESTURE_ACTIONS[uiGDbl], () -> {
            uiGDbl = (uiGDbl + 1) % GESTURE_ACTIONS.length;
            applySettings(); showGestureSettings();
        }));
        inner.addView(menuButton("Swipe up on desktop: " + GESTURE_ACTIONS[uiGUp], () -> {
            uiGUp = (uiGUp + 1) % GESTURE_ACTIONS.length;
            applySettings(); showGestureSettings();
        }));
        inner.addView(menuButton("Swipe down on desktop: " + GESTURE_ACTIONS[uiGDown], () -> {
            uiGDown = (uiGDown + 1) % GESTURE_ACTIONS.length;
            applySettings(); showGestureSettings();
        }));
        inner.addView(menuButton("Right-click desktop: Windows menu (fixed)", () -> {}));
        inner.addView(menuButton("Win key: app drawer (fixed)", () -> {}));
        inner.addView(menuButton("Ctrl+Alt+T: Termux (fixed)", () -> {}));
        inner.addView(menuButton("Stop button: " + (uiStop ? "Shown" : "Hidden"), () -> {
            uiStop = !uiStop; applySettings(); showGestureSettings();
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showSearchSettings() {
        LinearLayout inner = showPanel("Search");
        inner.addView(menuButton("Drawer search: " + (uiDrawerSearch ? "On" : "Off"), () -> {
            uiDrawerSearch = !uiDrawerSearch; applySettings(); showSearchSettings();
        }));
        inner.addView(menuButton("Recent apps first: " + (uiRecent ? "On" : "Off"), () -> {
            uiRecent = !uiRecent; applySettings(); filterApps(""); showSearchSettings();
        }));
        inner.addView(menuButton("Clear recent apps", () -> {
            getSharedPreferences("deskshelf", MODE_PRIVATE).edit()
                    .remove("recent").apply();
            filterApps(""); toast("Recent apps cleared"); showSearchSettings();
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showBackupSettings() {
        LinearLayout inner = showPanel("Backup & restore");
        inner.addView(menuButton("Export backup (layout + settings)", () -> {
            Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
                    .putExtra(Intent.EXTRA_TITLE, "deskshelf-backup.txt");
            try { startActivityForResult(create, 45); }
            catch (Exception e) { toast("No file picker available"); }
        }));
        inner.addView(menuButton("Import backup", () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain");
            try { startActivityForResult(pick, 46); }
            catch (Exception e) { toast("No file picker available"); }
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }
    private void showAdvancedSettings() {
        LinearLayout inner = showPanel("Advanced");
        String[] winSizes = {"Window size: 70%", "Window size: 90% (zoomed out)",
                "Window size: Full"};
        inner.addView(menuButton(winSizes[uiWinSize], () -> {
            uiWinSize = (uiWinSize + 1) % 3; applySettings(); showAdvancedSettings();
        }));
        inner.addView(menuButton("Reset desktop layout", () -> {
            desktopApps.clear(); shelfApps.clear();
            SharedPreferences.Editor ed =
                    getSharedPreferences("deskshelf", MODE_PRIVATE).edit();
            ed.remove("desktop").remove("shelf");
            for (String k : getSharedPreferences("deskshelf", MODE_PRIVATE)
                    .getAll().keySet())
                if (k.startsWith("folder_")) ed.remove(k);
            ed.apply();
            loadLayout(); rebuildDesktop(); rebuildShelfPins();
            toast("Layout reset"); showAdvancedSettings();
        }));
        inner.addView(menuButton("About: DeskShelf 2.7", () -> {
            toast("DeskShelf 2.7 - Chromebook-style desktop for scrcpy virtual displays");
        }));
        inner.addView(backRow(this::showUiSettings));
        finishPanel();
    }

    private void filterApps(String q) {
        shownApps.clear();
        String needle = q.trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty() && uiRecent) {
            String cur = getSharedPreferences("deskshelf", MODE_PRIVATE)
                    .getString("recent", "");
            for (String k : cur.split("\n")) {
                AppEntry e = byComponent(k.trim());
                if (e != null && !shownApps.contains(e)) shownApps.add(e);
            }
        }
        for (AppEntry e : allApps)
            if ((needle.isEmpty() || e.label.toLowerCase(Locale.ROOT).contains(needle))
                    && !shownApps.contains(e))
                shownApps.add(e);
        ((BaseAdapter) grid.getAdapter()).notifyDataSetChanged();
    }

    private void toggleDrawer() {
        drawerOpen = !drawerOpen;
        if (drawerOpen) {
            if (trayOpen) toggleTray();
            drawer.setVisibility(View.VISIBLE);
            search.setText("");
            filterApps("");
            if (motionEnabled()) {
                drawer.setAlpha(0f);
                drawer.setTranslationY(dp(36));
                drawer.animate().alpha(1f).translationY(0)
                        .setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
            }
            search.requestFocus();
            hideKeyboard();
        } else {
            if (motionEnabled()) {
                drawer.animate().alpha(0f).translationY(dp(24)).setDuration(160)
                        .withEndAction(() -> drawer.setVisibility(View.GONE)).start();
            } else drawer.setVisibility(View.GONE);
            root.requestFocus();
        }
    }

    private void toggleTray() {
        trayOpen = !trayOpen;
        trayPanel.setVisibility(trayOpen ? View.VISIBLE : View.GONE);
        if (trayOpen && motionEnabled()) {
            trayPanel.setAlpha(0f);
            trayPanel.setTranslationY(dp(20));
            trayPanel.animate().alpha(1f).translationY(0).setDuration(200)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    /** Launch in a freeform window where the OS allows it; bounds requested, OS decides. */
    private void launchApp(AppEntry e) {
        if (drawerOpen) toggleDrawer();
        SharedPreferences pr = getSharedPreferences("deskshelf", MODE_PRIVATE);
        String key = e.pkg + "/" + e.cls;
        String cur = pr.getString("recent", "");
        StringBuilder nb = new StringBuilder(key);
        for (String k : cur.split("\n"))
            if (!k.isEmpty() && !k.equals(key)) nb.append("\n").append(k);
        String[] parts = nb.toString().split("\n");
        StringBuilder capped = new StringBuilder();
        for (int i = 0; i < Math.min(12, parts.length); i++)
            capped.append(i == 0 ? "" : "\n").append(parts[i]);
        pr.edit().putString("recent", capped.toString()).apply();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName(e.pkg, e.cls));
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        try {
            int w = getResources().getDisplayMetrics().widthPixels;
            int h = getResources().getDisplayMetrics().heightPixels;
            // Zoomed out: ~90% of the desktop by default (UI Settings can change it).
            float frac = uiWinSize == 0 ? 0.70f : uiWinSize == 2 ? 0.99f : 0.92f;
            int ww = (int) (w * frac), hh = (int) ((h - dp(48)) * (frac + 0.04f));
            hh = Math.min(hh, h - dp(52));
            int top = Math.max(8, (h - dp(48) - hh) / 2);
            Rect bounds = new Rect((w - ww) / 2, top, (w + ww) / 2, top + hh);
            ActivityOptions opts = ActivityOptions.makeBasic();
            opts.setLaunchBounds(bounds);
            try { // FREEFORM windowing mode = 5 (hidden API, best-effort)
                opts.getClass().getMethod("setLaunchWindowingMode", int.class).invoke(opts, 5);
            } catch (Exception ignored) {}
            startActivity(i, opts.toBundle());
        } catch (Exception ex) {
            try { startActivity(i); }
            catch (Exception ex2) { toast("Could not launch " + e.label); }
        }
    }

    private void launchTermux() {
        AppEntry t = findApp("com.termux");
        if (t != null) launchApp(t);
        else toast("Termux is not installed");
    }

    /** Exit DeskShelf and return to the default (Samsung) home UI. */
    private void stopAndExit() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        } catch (Exception ignored) {}
        finishAndRemoveTask();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void startClock() {
        Runnable tick = new Runnable() {
            public void run() {
                if (clockView != null) {
                    String extra = "";
                    try {
                        android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                                getApplicationContext().getSystemService(WIFI_SERVICE);
                        if (wm != null && wm.isWifiEnabled()) extra += "Wi-Fi";
                    } catch (Exception ignored) {}
                    try {
                        Intent batt = registerReceiver(null,
                                new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                        if (batt != null) {
                            int level = batt.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
                            int scale = batt.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
                            if (level >= 0) extra += (extra.isEmpty() ? "" : "  ·  ") + Math.round(level * 100f / scale) + "%";
                        }
                    } catch (Exception ignored) {}
                    clockView.setText(extra.isEmpty() ? "Tray" : extra);
                }
                handler.postDelayed(this, 10000);
            }
        };
        tick.run();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        int code = ev.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) handleBack();
            return true; // consumed: Back/right-click never exits
        }
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            // Win / Super key toggles the app drawer
            if (code == KeyEvent.KEYCODE_META_LEFT || code == KeyEvent.KEYCODE_META_RIGHT) {
                toggleDrawer();
                return true;
            }
            // Ctrl+Alt+T launches Termux
            if (code == KeyEvent.KEYCODE_T && ev.isCtrlPressed() && ev.isAltPressed()) {
                launchTermux();
                return true;
            }
            if (code == KeyEvent.KEYCODE_ESCAPE) {
                if (contextPanel != null) { hideContextMenu(); return true; }
                if (drawerOpen) { toggleDrawer(); return true; }
                if (trayOpen) { toggleTray(); return true; }
            }
            // Enter in drawer launches first match
            if (drawerOpen && (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                if (!shownApps.isEmpty()) { launchApp(shownApps.get(0)); return true; }
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    /**
     * Back never exits DeskShelf. Over scrcpy a right-click is delivered as
     * Back, so Back on the desktop opens the Windows menu instead of turning
     * DeskShelf off. Exit is Stop DeskShelf in that menu (or the Stop button
     * if enabled in UI Settings).
     */
    private void handleBack() {
        // Same right-click may also arrive as a secondary-button press that
        // already opened a menu; don't let its Back twin close it.
        if (System.currentTimeMillis() - lastSecondaryAt < 800) return;
        if (contextPanel != null) hideContextMenu();
        else if (drawerOpen) toggleDrawer();
        else if (trayOpen) toggleTray();
        else showDesktopMenu();
    }
    @Override
    public void onBackPressed() { handleBack(); }
    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS
                && (ev.getActionButton() & MotionEvent.BUTTON_SECONDARY) != 0) {
            lastSecondaryAt = System.currentTimeMillis();
            if (contextPanel == null && !drawerOpen) showDesktopMenu();
            return true;
        }
        return super.onGenericMotionEvent(ev);
    }

    class AppAdapter extends BaseAdapter {
        public int getCount() { return shownApps.size(); }
        public Object getItem(int p) { return shownApps.get(p); }
        public long getItemId(int p) { return p; }
        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout box;
            ImageView iv; TextView tv;
            if (convert instanceof LinearLayout) {
                box = (LinearLayout) convert;
                iv = (ImageView) box.getChildAt(0);
                tv = (TextView) box.getChildAt(1);
            } else {
                box = new LinearLayout(MainActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER);
                box.setPadding(dp(2), dp(7), dp(2), dp(7));
                iv = new ImageView(MainActivity.this);
                box.addView(iv, new LinearLayout.LayoutParams(dp(iconDp() + 4), dp(iconDp() + 4)));
                tv = new TextView(MainActivity.this);
                tv.setTextColor(textColor());
                tv.setTextSize(8);
                tv.setGravity(Gravity.CENTER);
                tv.setMaxLines(2);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                box.addView(tv);
                box.setOnHoverListener((v, ev) -> {
                    boolean in = ev.getAction() == MotionEvent.ACTION_HOVER_ENTER;
                    v.setBackground(rounded(in ? Color.argb(44, 255, 255, 255) : Color.argb(0, 0, 0, 0), 14));
                    return false;
                });
            }
            final AppEntry e = shownApps.get(pos);
            iv.setLayoutParams(new LinearLayout.LayoutParams(
                    dp(drawerIconDp()), dp(drawerIconDp())));
            tv.setTextSize(labelSp());
            tv.setVisibility(uiLabelShow ? View.VISIBLE : View.GONE);
            iv.setImageDrawable(iconFor(e)); tv.setText(e.label); tv.setTextColor(textColor());
            box.setOnTouchListener(new View.OnTouchListener() {
                float downX, downY; boolean dragging = false;
                public boolean onTouch(View v, MotionEvent ev) {
                    if ((ev.getButtonState() & MotionEvent.BUTTON_SECONDARY) != 0
                            && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        showContextMenu(e, "drawer");
                        return true;
                    }
                    switch (ev.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downX = ev.getRawX(); downY = ev.getRawY(); dragging = false;
                            return false;
                        case MotionEvent.ACTION_MOVE:
                            if (!dragging && Math.hypot(ev.getRawX() - downX,
                                    ev.getRawY() - downY) > dp(22)) {
                                dragging = true;
                                beginDragSuppressMenu(v);
                                drawer.setAlpha(0.15f); // reveal drop targets, keep touch stream
                                showDragGhost(e, ev.getRawX(), ev.getRawY());
                            }
                            if (dragging) { moveDragGhost(ev.getRawX(), ev.getRawY()); return true; }
                            return false;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (dragging) {
                                dragging = false;
                                dropDraggedApp(e, ev.getRawX(), ev.getRawY());
                                return true;
                            }
                            return false;
                    }
                    return false;
                }
            });
            iv.setImageDrawable(iconFor(e));
            tv.setText(e.label);
            return box;
        }
    }

}
