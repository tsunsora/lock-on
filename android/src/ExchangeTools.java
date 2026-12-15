package app.lockon.rustlab;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.print.PrintManager;
import android.view.Gravity;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** User-directed deck exchange. The shared Rust reader validates a list before we offer to add a copy. */
final class ExchangeTools {
    private static final int OPEN = 70, SAVE = 71;
    private static final String[] SORTS = {"Level", "Cost", "Number", "Name", "Quantity"};
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();

    private static SharedPreferences prefs(MainActivity a) {
        return a.getSharedPreferences("exchange", Context.MODE_PRIVATE);
    }

    static void menu(MainActivity a) {
        int order = prefs(a).getInt("order", 0);
        String[] options = {
            "Import a list or code", "Open a list file", "View, copy or share text",
            "Deck QR code", "Deck image", "Print registration sheet",
            "Save registration sheet as HTML", "Sort within card type · " + SORTS[order],
            "Edit current deck as text"
        };
        new AlertDialog.Builder(a).setTitle("Import & export").setItems(options, (dialog, i) -> {
            if (i == 0) paste(a, "");
            if (i == 1) {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                pick(a, intent, OPEN);
            }
            if (i == 2) a.query("exchange", "text", order, reply -> text(a, reply.optString("text")));
            if (i == 3 || i == 4) {
                boolean qr = i == 3;
                a.query("exchange", qr ? "qr" : "poster", order, reply -> render(a, reply, qr));
            }
            if (i == 5 || i == 6) {
                a.query("exchange", "sheet", order, reply -> {
                    String html = reply.optString("html");
                    if (i == 5) print(a, html);
                    else saveText(a, html, "html", "text/html");
                });
            }
            if (i == 7) {
                new AlertDialog.Builder(a).setTitle("Sort within card type")
                    .setSingleChoiceItems(SORTS, order, (d, chosen) -> {
                        prefs(a).edit().putInt("order", chosen).apply();
                        d.dismiss();
                        menu(a);
                    }).setNegativeButton("Cancel", null).show();
            }
            if (i == 8) a.query("exchange", "text", order, reply -> edit(a, reply));
        }).setNegativeButton("Close", null).show();
    }

    private static void edit(MainActivity a, JSONObject reply) {
        EditText field = new EditText(a);
        field.setText(reply.optString("text"));
        field.setMinLines(5);
        field.setMaxLines(12);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setPadding(a.dp(20), a.dp(12), a.dp(20), a.dp(12));
        AlertDialog editor = new AlertDialog.Builder(a).setTitle("Edit current deck as text")
            .setView(field).setNegativeButton("Cancel", null).setPositiveButton("Review", null).create();
        editor.show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String change = "{\"source\":" + JSONObject.quote(reply.optString("source"))
                + ",\"text\":" + JSONObject.quote(field.getText().toString()) + "}";
            a.query("exchange", change, 6, result -> {
                if (!editor.isShowing()) return;
                new AlertDialog.Builder(a).setTitle("Replace name, tags and card list?")
                    .setMessage(result.optString("preview"))
                    .setNegativeButton("Keep editing", null)
                    .setPositiveButton("Save changes", (d, i) -> {
                        editor.dismiss();
                        a.send("replaceList", change, 0);
                    }).show();
            });
        });
    }

    private static void paste(MainActivity a, String input) {
        EditText field = new EditText(a);
        field.setText(input);
        field.setHint("# Deck name\n4 GD01-001\n// Side deck\n2 GD01-002");
        field.setMinLines(5);
        field.setMaxLines(12);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setPadding(a.dp(20), a.dp(12), a.dp(20), a.dp(12));
        new AlertDialog.Builder(a).setTitle("Import a list or code").setView(field)
            .setPositiveButton("Review", (d, i) -> preview(a, field.getText().toString()))
            .setNegativeButton("Cancel", null).show();
    }

    private static void preview(MainActivity a, String input) {
        a.query("exchange", input, 5, reply -> {
            String backup = reply.optString("backup");
            new AlertDialog.Builder(a).setTitle("Add as new decks?")
                .setMessage(reply.optString("summary") + "\n\nExisting decks will stay unchanged.")
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Edit list", (d, i) -> paste(a, input))
                .setPositiveButton("Import", (d, i) -> a.send("paste", backup, 0)).show();
        });
    }

    private static void text(MainActivity a, String text) {
        new AlertDialog.Builder(a).setTitle("Deck list").setMessage(text)
            .setNeutralButton("Save", (d, i) -> saveText(a, text, "txt", "text/plain"))
            .setNegativeButton("Copy", (d, i) -> {
                ClipboardManager manager = (ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
                manager.setPrimaryClip(ClipData.newPlainText("Deck list", text));
                Toast.makeText(a, "Deck list copied", Toast.LENGTH_SHORT).show();
            })
            .setPositiveButton("Share", (d, i) -> share(a, new Intent(Intent.ACTION_SEND)
                .setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))).show();
    }

    private static void share(MainActivity a, Intent data) {
        try { a.startActivity(Intent.createChooser(data, "Share deck")); }
        catch (ActivityNotFoundException e) { a.show("Sharing unavailable", "Save a file instead."); }
    }

    private static void pick(MainActivity a, Intent intent, int code) {
        try { a.startActivityForResult(intent, code); }
        catch (ActivityNotFoundException e) { a.show("File picker unavailable", "Enable a system document picker."); }
    }

    private static void saveText(MainActivity a, String text, String extension, String type) {
        worker.execute(() -> {
            File file = cacheFile(a, extension);
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ex) { error(a, ex); return; }
            a.runOnUiThread(() -> { if (!a.isDestroyed()) save(a, file, type); });
        });
    }

    private static File cacheFile(MainActivity a, String extension) {
        return new File(a.getCacheDir(), "Lock-On-" + UUID.randomUUID() + "." + extension);
    }

    private static void save(MainActivity a, File file, String type) {
        // The picker can recreate the activity. Only allow our generated cache names.
        prefs(a).edit().putString("pending", file.getName()).apply();
        pick(a, new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(type)
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, file.getName()), SAVE);
    }

    static void result(MainActivity a, int code, int status, Intent data) {
        String pending = prefs(a).getString("pending", "");
        if (code == SAVE) prefs(a).edit().remove("pending").apply();
        if (status != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { a.show("Unsupported file", "Choose a document provider."); return; }
        worker.execute(() -> {
            try {
                if (code == OPEN) {
                    String input=MainActivity.read(a.getContentResolver().openInputStream(uri),1024*1024);
                    a.runOnUiThread(() -> { if (!a.isDestroyed()) preview(a, input); });
                } else if (code == SAVE) {
                    if (!pending.matches("Lock-On-[a-f0-9-]{36}\\.(txt|html|png)"))
                        throw new IOException("Export unavailable. Please try again.");
                    try (InputStream in = new FileInputStream(new File(a.getCacheDir(), pending));
                         OutputStream out = a.getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException("Could not open the destination.");
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    }
                    a.runOnUiThread(() -> Toast.makeText(a, "Deck saved", Toast.LENGTH_SHORT).show());
                }
            } catch (Exception e) { error(a, e); }
        });
    }

    private static void error(MainActivity a, Exception e) {
        a.runOnUiThread(() -> {
            if (!a.isDestroyed()) a.show("Could not transfer deck", e.getMessage());
        });
    }

    private static void print(MainActivity a, String html) {
        PrintManager manager = (PrintManager)a.getSystemService(Context.PRINT_SERVICE);
        if (manager == null) { a.show("Printing unavailable", "Save the registration sheet as HTML instead."); return; }
        try {
            WebView page = new WebView(a);
            page.getSettings().setAllowFileAccess(false);
            page.getSettings().setAllowContentAccess(false);
            page.getSettings().setBlockNetworkLoads(true);
            page.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    if (a.isDestroyed()) { view.destroy(); return; }
                    view.setWebViewClient(null);
                    String name = "Lock On registration";
                    try { manager.print(name, view.createPrintDocumentAdapter(name), null); }
                    catch (RuntimeException e) { view.destroy(); error(a, e); }
                }
            });
            page.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
        } catch (RuntimeException e) { a.show("Printing unavailable", "Save the registration sheet as HTML instead."); }
    }

    private static void render(MainActivity a, JSONObject data, boolean qr) {
        worker.execute(() -> {
            try {
                Bitmap image = qr ? qrBitmap(data.optString("grid"), 1024) : poster(a, data);
                File file = cacheFile(a, "png");
                try (OutputStream out = new FileOutputStream(file)) {
                    if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Could not encode PNG.");
                }
                a.runOnUiThread(() -> {
                    if (a.isDestroyed()) return;
                    ImageView preview = new ImageView(a);
                    preview.setImageBitmap(image);
                    preview.setAdjustViewBounds(true);
                    preview.setContentDescription(qr ? "Deck QR code" : "Deck image");
                    ScrollView scroll = new ScrollView(a);
                    scroll.addView(preview, -1, -2);
                    new AlertDialog.Builder(a).setTitle(qr ? "QR · Main and resources" : "Image · Main deck")
                        .setView(scroll).setNegativeButton("Close", null)
                        .setNeutralButton("Save", (d, i) -> save(a, file, "image/png"))
                        .setPositiveButton("Share", (d, i) -> {
                            Uri uri = new Uri.Builder().scheme("content").authority(ExchangeProvider.AUTHORITY)
                                    .appendPath(file.getName()).build();
                            Intent intent = new Intent(Intent.ACTION_SEND).setType("image/png")
                                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            intent.setClipData(ClipData.newRawUri("Deck", uri));
                            share(a, intent);
                        }).show();
                });
            } catch (Exception e) { error(a, e); }
        });
    }

    private static Bitmap qrBitmap(String grid, int pixels) {
        int width = (int)Math.sqrt(grid.length());
        int scale = pixels / (width + 8);
        int size = scale * (width + 8);
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(Color.WHITE);
        Paint ink = new Paint();
        ink.setColor(Color.BLACK);
        for (int i = 0; i < grid.length(); i++) {
            if (grid.charAt(i) == '0') continue;
            int x = (4 + i % width) * scale, y = (4 + i / width) * scale;
            canvas.drawRect(x, y, x + scale, y + scale, ink);
        }
        return image;
    }

    private static void line(Canvas c, String text, float x, float y, int width, int size, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(color);
        p.setTextSize(size);
        String flat = text.replace('\n', ' ');
        int end = p.breakText(flat, true, width, null);
        c.drawText(flat, 0, end, x, y, p);
    }

    private static Bitmap poster(MainActivity a, JSONObject data) throws Exception {
        JSONArray cards = data.getJSONArray("cards");
        int rows = (cards.length() + 4) / 5;
        Bitmap image = Bitmap.createBitmap(1200, 296 + rows * 352, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(0xff0d1527);
        line(canvas, "LOCK ON    /    " + data.getInt("total") + " CARDS", 30, 53, 880, 26, 0xff66e3d5);
        line(canvas, data.optString("name"), 30, 116, 880, 48, Color.WHITE);
        line(canvas, data.optString("types"), 30, 172, 880, 24, 0xffdae6f4);
        line(canvas, data.optString("levels"), 30, 218, 880, 23, 0xffdae6f4);
        String grid = data.optString("grid");
        if (!grid.isEmpty()) {
            Bitmap code = qrBitmap(grid, 240);
            canvas.drawBitmap(code, 1050 - code.getWidth()/2f, 136 - code.getHeight()/2f, null);
            code.recycle();
        }
        Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
        for (int i = 0; i < cards.length(); i++) {
            JSONObject card = cards.getJSONObject(i);
            int x = 24 + (i % 5) * 232, y = 266 + (i / 5) * 352;
            String key = card.optString("art");
            Bitmap art = null;
            if (!key.isEmpty()) {
                try (InputStream stream = a.artStream(key)) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inSampleSize = 2;
                    art = BitmapFactory.decodeStream(stream, null, opts);
                } catch (IOException ignored) { /* Number and name are still available offline. */ }
            }
            if (art == null) {
                Paint panel = new Paint();
                panel.setColor(0xff192740);
                canvas.drawRoundRect(x, y, x+216, y+302, 14, 14, panel);
                line(canvas, card.optString("name"), x+8, y+150, 200, 20, Color.WHITE);
            } else {
                canvas.drawBitmap(art, null, new Rect(x, y, x+216, y+302), smooth);
                art.recycle();
            }
            line(canvas, card.getInt("qty") + "×   " + card.getString("printing"), x+4, y+332, 212, 22, Color.WHITE);
        }
        return image;
    }
}
