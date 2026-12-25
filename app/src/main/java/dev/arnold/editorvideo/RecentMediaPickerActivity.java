package dev.arnold.editorvideo;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Selector automático estilo InShot (RECIENTE, pestañas VÍDEO / FOTO / TODAS, grilla 3 columnas,
 * selección múltiple con orden y botón verde flotante ✓). Incluye botón opcional "Carpetas…" como respaldo.
 */
public class RecentMediaPickerActivity extends Activity {
    static final String EXTRA_MODE = "mode";
    static final String EXTRA_URIS = "selected_uris";
    static final String EXTRA_IS_IMAGES = "selected_is_images";

    static final int MODE_MULTI_VIDEO_IMAGE = 1;
    static final int MODE_SINGLE_VIDEO = 2;
    static final int MODE_SINGLE_AUDIO = 3;
    static final int MODE_SINGLE_SRT = 4;

    private static final int REQ_PERM = 501;
    private static final int REQ_FALLBACK_DOC = 502;

    private static final int TAB_VIDEO = 0;
    private static final int TAB_PHOTO = 1;
    private static final int TAB_ALL = 2;

    private int mode = MODE_SINGLE_VIDEO;
    private int currentTab = TAB_VIDEO;
    private String currentBucket = MediaScanner.BUCKET_ALL;

    private final ArrayList<MediaScanner.MediaEntry> allItems = new ArrayList<>();
    private final ArrayList<MediaScanner.MediaEntry> visibleItems = new ArrayList<>();
    private final ArrayList<MediaScanner.MediaEntry> selected = new ArrayList<>();

    private Spinner bucketSpinner;
    private TextView tabVideo, tabPhoto, tabAll, statusText, selCountText;
    private LinearLayout permBanner, bottomBar, selStrip;
    private GridView gridView;
    private ListView listView;
    private Button confirmBtn;

    private MediaGridAdapter gridAdapter;
    private SimpleListAdapter listAdapter;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService thumbPool;
    private LruCache<String, Bitmap> thumbCache;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mode = getIntent().getIntExtra(EXTRA_MODE, MODE_SINGLE_VIDEO);

        int maxKb = (int) Math.min(24 * 1024, Runtime.getRuntime().maxMemory() / 1024 / 12);
        thumbCache = new LruCache<String, Bitmap>(Math.max(4096, maxKb)) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
        thumbPool = Executors.newFixedThreadPool(3);

        buildUi();
        if (hasMediaPermission()) {
            loadMediaAsync();
        } else {
            requestMediaPermissions();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101216);

        // Barra superior: Atrás + RECIENTE dropdown + botón opcional Carpetas…
        LinearLayout top = Ui.row(this);
        top.setBackgroundColor(0xFF171A20);
        int p = Ui.dp(this, 8);
        top.setPadding(p, p, p, p);

        Button backBtn = Ui.flatButton(this, "←", 0x00000000, Color.WHITE, v -> finish());
        top.addView(backBtn, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 40)));

        bucketSpinner = new Spinner(this);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        spLp.leftMargin = Ui.dp(this, 6);
        bucketSpinner.setLayoutParams(spLp);
        bucketSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                Object item = parent.getItemAtPosition(pos);
                if (item != null) {
                    currentBucket = item.toString();
                    applyFilter();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        top.addView(bucketSpinner);

        Button folderFallback = Ui.chipButton(this, "Carpetas…", 0xFF282E38, 0xFFCFD8DC, v -> openFallbackPicker());
        top.addView(folderFallback);
        root.addView(top);

        // Pestañas VÍDEO / FOTO / TODAS (solo en modo multi video+foto)
        if (mode == MODE_MULTI_VIDEO_IMAGE) {
            LinearLayout tabs = Ui.row(this);
            tabs.setBackgroundColor(0xFF171A20);
            tabVideo = makeTab("VÍDEO", TAB_VIDEO);
            tabPhoto = makeTab("FOTO", TAB_PHOTO);
            tabAll = makeTab("TODAS", TAB_ALL);
            tabs.addView(tabVideo);
            tabs.addView(tabPhoto);
            tabs.addView(tabAll);
            root.addView(tabs);
            updateTabStyles();
        }

        // Banner de permisos si hace falta
        permBanner = Ui.col(this);
        permBanner.setBackgroundColor(0xFF2B2118);
        permBanner.setVisibility(View.GONE);
        TextView permTxt = Ui.text(this, "Necesitamos permiso para mostrar tus videos y fotos automáticamente aquí.", 13);
        permTxt.setTextColor(0xFFFFE0B2);
        permBanner.addView(permTxt);
        LinearLayout permRow = Ui.row(this);
        permRow.addView(Ui.accentButton(this, "Permitir acceso", 0xFF2ECC71, v -> requestMediaPermissions()));
        View sp = new View(this);
        permRow.addView(sp, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
        permRow.addView(Ui.chipButton(this, "Buscar en carpetas…", 0xFF37474F, Color.WHITE, v -> openFallbackPicker()));
        permBanner.addView(permRow);
        root.addView(permBanner);

        statusText = Ui.text(this, "Escaneando archivos recientes…", 13);
        statusText.setTextColor(0xFFB0BEC5);
        statusText.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        root.addView(statusText);

        // Contenido principal: Grid 3 columnas para videos/fotos, Lista para audio/.srt
        FrameLayout body = new FrameLayout(this);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(body, bodyLp);

        if (mode == MODE_SINGLE_AUDIO || mode == MODE_SINGLE_SRT) {
            listView = new ListView(this);
            listView.setDividerHeight(Ui.dp(this, 1));
            listAdapter = new SimpleListAdapter();
            listView.setAdapter(listAdapter);
            listView.setOnItemClickListener((parent, view, pos, id) -> {
                if (pos >= 0 && pos < visibleItems.size()) {
                    returnSingle(visibleItems.get(pos));
                }
            });
            body.addView(listView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            gridView = new GridView(this);
            gridView.setNumColumns(3);
            gridView.setHorizontalSpacing(Ui.dp(this, 3));
            gridView.setVerticalSpacing(Ui.dp(this, 3));
            gridView.setPadding(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
            gridView.setClipToPadding(false);
            gridAdapter = new MediaGridAdapter();
            gridView.setAdapter(gridAdapter);
            gridView.setOnItemClickListener((parent, view, pos, id) -> {
                if (pos < 0 || pos >= visibleItems.size()) return;
                MediaScanner.MediaEntry item = visibleItems.get(pos);
                if (mode == MODE_SINGLE_VIDEO) {
                    returnSingle(item);
                } else {
                    toggleSelection(item);
                }
            });
            body.addView(gridView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // Barra inferior de selección múltiple (con botón verde flotante ✓)
        if (mode == MODE_MULTI_VIDEO_IMAGE) {
            bottomBar = new LinearLayout(this);
            bottomBar.setOrientation(LinearLayout.VERTICAL);
            bottomBar.setBackgroundColor(0xFF1A1E26);
            int bp = Ui.dp(this, 8);
            bottomBar.setPadding(bp, bp, bp, bp);

            LinearLayout topRow = Ui.row(this);
            selCountText = Ui.text(this, "Selecciona uno o más clips", 13);
            selCountText.setTextColor(Color.WHITE);
            topRow.addView(selCountText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button clearBtn = Ui.chipButton(this, "🗑 Limpiar", 0xFF332222, 0xFFFF8A80, v -> {
                selected.clear();
                refreshSelectionBar();
                if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
            });
            topRow.addView(clearBtn);

            View gap = new View(this);
            topRow.addView(gap, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));

            confirmBtn = Ui.accentButton(this, "✓", 0xFF2ECC71, v -> returnMultiple());
            confirmBtn.setTextSize(18);
            confirmBtn.setEnabled(false);
            topRow.addView(confirmBtn, new LinearLayout.LayoutParams(Ui.dp(this, 60), Ui.dp(this, 42)));
            bottomBar.addView(topRow);

            HorizontalScrollView hsv = new HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            selStrip = Ui.row(this);
            hsv.addView(selStrip);
            bottomBar.addView(hsv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));

            root.addView(bottomBar);
        }

        setContentView(root);
    }

    private TextView makeTab(String label, int tabId) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tv.setOnClickListener(v -> {
            currentTab = tabId;
            updateTabStyles();
            applyFilter();
        });
        return tv;
    }

    private void updateTabStyles() {
        if (tabVideo == null) return;
        styleTab(tabVideo, currentTab == TAB_VIDEO);
        styleTab(tabPhoto, currentTab == TAB_PHOTO);
        styleTab(tabAll, currentTab == TAB_ALL);
    }

    private void styleTab(TextView tv, boolean active) {
        tv.setTextColor(active ? 0xFF2ECC71 : 0xFF90A4AE);
        tv.setBackgroundColor(active ? 0xFF222833 : 0xFF171A20);
    }

    private boolean hasMediaPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (mode == MODE_SINGLE_AUDIO) {
                return checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
            }
            if (mode == MODE_SINGLE_SRT) {
                return true; // MediaStore.Files / Downloads propios
            }
            boolean vid = checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
            boolean img = checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
            boolean partial = Build.VERSION.SDK_INT >= 34
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED;
            return vid || img || partial;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaPermissions() {
        ArrayList<String> perms = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            if (mode == MODE_SINGLE_AUDIO) {
                perms.add(Manifest.permission.READ_MEDIA_AUDIO);
            } else {
                perms.add(Manifest.permission.READ_MEDIA_VIDEO);
                if (mode == MODE_MULTI_VIDEO_IMAGE) perms.add(Manifest.permission.READ_MEDIA_IMAGES);
                if (Build.VERSION.SDK_INT >= 34) {
                    perms.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
                }
            }
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        requestPermissions(perms.toArray(new String[0]), REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == REQ_PERM) {
            if (hasMediaPermission()) {
                permBanner.setVisibility(View.GONE);
                loadMediaAsync();
            } else {
                permBanner.setVisibility(View.VISIBLE);
                statusText.setText("Sin permiso de galería. Pulsa 'Permitir acceso' o usa 'Carpetas…'.");
            }
        }
    }

    private void loadMediaAsync() {
        statusText.setText("Escaneando archivos recientes…");
        new Thread(() -> {
            List<MediaScanner.MediaEntry> scanned;
            if (mode == MODE_SINGLE_AUDIO) {
                scanned = MediaScanner.scanAudio(this);
            } else if (mode == MODE_SINGLE_SRT) {
                scanned = MediaScanner.scanSrtFiles(this);
            } else if (mode == MODE_MULTI_VIDEO_IMAGE) {
                scanned = MediaScanner.scanVideosAndImages(this, true, true);
            } else {
                scanned = MediaScanner.scanVideosAndImages(this, true, false);
            }
            List<String> buckets = MediaScanner.extractBuckets(scanned);
            mainHandler.post(() -> {
                allItems.clear();
                allItems.addAll(scanned);
                ArrayAdapter<String> spAdapter = new ArrayAdapter<>(this,
                        android.R.layout.simple_spinner_dropdown_item, buckets);
                bucketSpinner.setAdapter(spAdapter);
                currentBucket = MediaScanner.BUCKET_ALL;
                applyFilter();
            });
        }).start();
    }

    private void applyFilter() {
        visibleItems.clear();
        for (MediaScanner.MediaEntry e : allItems) {
            if (!MediaScanner.BUCKET_ALL.equals(currentBucket) && !currentBucket.equals(e.bucket)) continue;
            if (mode == MODE_MULTI_VIDEO_IMAGE) {
                if (currentTab == TAB_VIDEO && e.isImage) continue;
                if (currentTab == TAB_PHOTO && !e.isImage) continue;
            }
            visibleItems.add(e);
        }
        if (visibleItems.isEmpty()) {
            statusText.setText("No se encontraron archivos aquí. Prueba otra carpeta arriba o 'Carpetas…'.");
        } else {
            statusText.setText(visibleItems.size() + " archivos encontrados");
        }
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        if (listAdapter != null) listAdapter.notifyDataSetChanged();
    }

    private void toggleSelection(MediaScanner.MediaEntry entry) {
        int idx = indexOfSelected(entry);
        if (idx >= 0) {
            selected.remove(idx);
        } else {
            selected.add(entry);
        }
        refreshSelectionBar();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
    }

    private int indexOfSelected(MediaScanner.MediaEntry entry) {
        for (int i = 0; i < selected.size(); i++) {
            if (selected.get(i).uri.equals(entry.uri)) return i;
        }
        return -1;
    }

    private void refreshSelectionBar() {
        if (selCountText == null) return;
        int n = selected.size();
        selCountText.setText(n == 0 ? "Selecciona uno o más clips"
                : (n == 1 ? "1 seleccionado" : n + " seleccionados"));
        confirmBtn.setEnabled(n > 0);
        confirmBtn.setAlpha(n > 0 ? 1f : 0.45f);

        selStrip.removeAllViews();
        for (int i = 0; i < selected.size(); i++) {
            final MediaScanner.MediaEntry e = selected.get(i);
            String label = (i + 1) + ". " + truncate(e.name, 14) + " ✕";
            Button chip = Ui.chipButton(this, label, 0xFF263238, Color.WHITE, v -> {
                selected.remove(e);
                refreshSelectionBar();
                if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 6);
            selStrip.addView(chip, lp);
        }
    }

    private void returnSingle(MediaScanner.MediaEntry entry) {
        Intent out = new Intent();
        out.setData(entry.uri);
        ArrayList<String> uris = new ArrayList<>();
        uris.add(entry.uri.toString());
        out.putStringArrayListExtra(EXTRA_URIS, uris);
        out.putExtra(EXTRA_IS_IMAGES, new boolean[]{entry.isImage});
        setResult(RESULT_OK, out);
        finish();
    }

    private void returnMultiple() {
        if (selected.isEmpty()) return;
        Intent out = new Intent();
        ArrayList<String> uris = new ArrayList<>();
        boolean[] imgs = new boolean[selected.size()];
        for (int i = 0; i < selected.size(); i++) {
            uris.add(selected.get(i).uri.toString());
            imgs[i] = selected.get(i).isImage;
        }
        out.putStringArrayListExtra(EXTRA_URIS, uris);
        out.putExtra(EXTRA_IS_IMAGES, imgs);
        out.setData(selected.get(0).uri);
        setResult(RESULT_OK, out);
        finish();
    }

    private void openFallbackPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        if (mode == MODE_SINGLE_AUDIO) {
            i.setType("audio/*");
        } else if (mode == MODE_SINGLE_SRT) {
            i.setType("*/*");
        } else if (mode == MODE_MULTI_VIDEO_IMAGE) {
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*"});
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        } else {
            i.setType("video/*");
        }
        try {
            startActivityForResult(i, REQ_FALLBACK_DOC);
        } catch (Exception e) {
            Ui.toast(this, "No se pudo abrir el selector de carpetas.");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FALLBACK_DOC || res != RESULT_OK || data == null) return;
        ArrayList<String> uris = new ArrayList<>();
        ArrayList<Boolean> imgs = new ArrayList<>();
        ClipData cd = data.getClipData();
        if (cd != null && cd.getItemCount() > 0) {
            for (int i = 0; i < cd.getItemCount(); i++) {
                Uri u = cd.getItemAt(i).getUri();
                if (u != null) {
                    takePersistable(u);
                    uris.add(u.toString());
                    imgs.add(isImageUri(u));
                }
            }
        } else if (data.getData() != null) {
            Uri u = data.getData();
            takePersistable(u);
            uris.add(u.toString());
            imgs.add(isImageUri(u));
        }
        if (uris.isEmpty()) return;
        boolean[] imgArr = new boolean[imgs.size()];
        for (int i = 0; i < imgs.size(); i++) imgArr[i] = imgs.get(i);
        Intent out = new Intent();
        out.setData(Uri.parse(uris.get(0)));
        out.putStringArrayListExtra(EXTRA_URIS, uris);
        out.putExtra(EXTRA_IS_IMAGES, imgArr);
        setResult(RESULT_OK, out);
        finish();
    }

    private void takePersistable(Uri u) {
        try {
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
    }

    private boolean isImageUri(Uri u) {
        String mime = getContentResolver().getType(u);
        return mime != null && mime.startsWith("image/");
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    @Override
    protected void onDestroy() {
        if (thumbPool != null) thumbPool.shutdownNow();
        if (thumbCache != null) thumbCache.evictAll();
        super.onDestroy();
    }

    private final class MediaGridAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleItems.size(); }
        @Override public Object getItem(int pos) { return visibleItems.get(pos); }
        @Override public long getItemId(int pos) { return visibleItems.get(pos).id; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            MediaScanner.MediaEntry item = visibleItems.get(pos);
            int cellSize = Math.max(Ui.dp(RecentMediaPickerActivity.this, 100),
                    (getResources().getDisplayMetrics().widthPixels - Ui.dp(RecentMediaPickerActivity.this, 14)) / 3);

            FrameLayout box;
            ImageView img;
            TextView badgeDur, badgeSel;
            if (convertView instanceof FrameLayout) {
                box = (FrameLayout) convertView;
                img = (ImageView) box.getChildAt(0);
                badgeDur = (TextView) box.getChildAt(1);
                badgeSel = (TextView) box.getChildAt(2);
            } else {
                box = new FrameLayout(RecentMediaPickerActivity.this);
                box.setLayoutParams(new GridView.LayoutParams(cellSize, cellSize));
                box.setBackgroundColor(0xFF1E232B);

                img = new ImageView(RecentMediaPickerActivity.this);
                img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                box.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                badgeDur = new TextView(RecentMediaPickerActivity.this);
                badgeDur.setTextColor(Color.WHITE);
                badgeDur.setTextSize(11);
                badgeDur.setTypeface(Typeface.DEFAULT_BOLD);
                badgeDur.setBackgroundColor(0xAA000000);
                badgeDur.setPadding(Ui.dp(RecentMediaPickerActivity.this, 5), Ui.dp(RecentMediaPickerActivity.this, 2),
                        Ui.dp(RecentMediaPickerActivity.this, 5), Ui.dp(RecentMediaPickerActivity.this, 2));
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.gravity = Gravity.BOTTOM | Gravity.START;
                dlp.leftMargin = Ui.dp(RecentMediaPickerActivity.this, 4);
                dlp.bottomMargin = Ui.dp(RecentMediaPickerActivity.this, 4);
                box.addView(badgeDur, dlp);

                badgeSel = new TextView(RecentMediaPickerActivity.this);
                badgeSel.setTextColor(Color.WHITE);
                badgeSel.setTextSize(12);
                badgeSel.setTypeface(Typeface.DEFAULT_BOLD);
                badgeSel.setGravity(Gravity.CENTER);
                FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(Ui.dp(RecentMediaPickerActivity.this, 26), Ui.dp(RecentMediaPickerActivity.this, 26));
                slp.gravity = Gravity.TOP | Gravity.END;
                slp.topMargin = Ui.dp(RecentMediaPickerActivity.this, 5);
                slp.rightMargin = Ui.dp(RecentMediaPickerActivity.this, 5);
                box.addView(badgeSel, slp);
            }

            badgeDur.setText(item.isImage ? "FOTO" : MediaScanner.formatBadgeDuration(item.durationMs));
            int selIdx = indexOfSelected(item);
            if (selIdx >= 0) {
                GradientDrawable gd = new GradientDrawable();
                gd.setShape(GradientDrawable.OVAL);
                gd.setColor(0xFF2ECC71);
                badgeSel.setBackground(gd);
                badgeSel.setText(String.valueOf(selIdx + 1));
                badgeSel.setVisibility(View.VISIBLE);
                box.setForeground(makeBorder(0xFF2ECC71));
            } else {
                badgeSel.setVisibility(View.GONE);
                box.setForeground(null);
            }

            String key = item.uri.toString();
            img.setTag(key);
            Bitmap cached = thumbCache.get(key);
            if (cached != null && !cached.isRecycled()) {
                img.setImageBitmap(cached);
            } else {
                img.setImageBitmap(null);
                thumbPool.execute(() -> {
                    Bitmap bmp = loadThumb(item);
                    if (bmp != null) {
                        thumbCache.put(key, bmp);
                        mainHandler.post(() -> {
                            if (key.equals(img.getTag())) img.setImageBitmap(bmp);
                        });
                    }
                });
            }
            return box;
        }

        private GradientDrawable makeBorder(int color) {
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(0x00000000);
            gd.setStroke(Ui.dp(RecentMediaPickerActivity.this, 3), color);
            return gd;
        }

        private Bitmap loadThumb(MediaScanner.MediaEntry item) {
            try {
                return getContentResolver().loadThumbnail(item.uri, new Size(220, 220), null);
            } catch (Exception e) {
                return null;
            }
        }
    }

    private final class SimpleListAdapter extends BaseAdapter {
        @Override public int getCount() { return visibleItems.size(); }
        @Override public Object getItem(int pos) { return visibleItems.get(pos); }
        @Override public long getItemId(int pos) { return visibleItems.get(pos).id; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            MediaScanner.MediaEntry item = visibleItems.get(pos);
            LinearLayout row = (convertView instanceof LinearLayout) ? (LinearLayout) convertView : Ui.col(RecentMediaPickerActivity.this);
            row.removeAllViews();
            row.setBackgroundColor(0xFF161A20);
            String icon = item.isAudio ? "🎵 " : (item.isSrt ? "📄 " : "🎬 ");
            TextView title = Ui.text(RecentMediaPickerActivity.this, icon + item.name, 15);
            title.setTextColor(Color.WHITE);
            row.addView(title);
            String sub = item.isAudio
                    ? ("Duración: " + MediaScanner.formatBadgeDuration(item.durationMs) + " · " + formatSize(item.sizeBytes))
                    : (item.bucket + " · " + formatSize(item.sizeBytes));
            TextView detail = Ui.text(RecentMediaPickerActivity.this, sub, 12);
            detail.setTextColor(0xFF90A4AE);
            row.addView(detail);
            return row;
        }

        private String formatSize(long bytes) {
            if (bytes < 1024) return bytes + " B";
            if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
            return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
        }
    }
}
