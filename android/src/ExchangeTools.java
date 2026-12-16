package app.lockon.rustlab;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.print.PrintManager;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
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
        a.alert("Import & export").setItems(options, (dialog, i) -> {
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
                a.alert("Sort within card type")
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
        AlertDialog editor = a.alert("Edit current deck as text")
            .setView(field).setNegativeButton("Cancel", null).setPositiveButton("Review", null).create();
        editor.show();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String change = "{\"source\":" + JSONObject.quote(reply.optString("source"))
                + ",\"text\":" + JSONObject.quote(field.getText().toString()) + "}";
            a.query("exchange", change, 6, result -> {
                if (!editor.isShowing()) return;
                a.alert("Replace name, tags and card list?")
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
        a.alert("Import a list or code").setView(field)
            .setPositiveButton("Review", (d, i) -> preview(a, field.getText().toString()))
            .setNegativeButton("Cancel", null).show();
    }

    private static void preview(MainActivity a, String input) {
        a.query("exchange", input, 5, reply -> {
            String backup = reply.optString("backup");
            a.alert("Add as new decks?")
                .setMessage(reply.optString("summary") + "\n\nExisting decks will stay unchanged.")
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Edit list", (d, i) -> paste(a, input))
                .setPositiveButton("Import", (d, i) -> a.send("paste", backup, 0)).show();
        });
    }

    private static void text(MainActivity a, String text) {
        a.alert("Deck list").setMessage(text)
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
                Bitmap image = qr ? qrBitmap(data.optString("grid"), 1024) : new Poster(a).draw(data);
                // Long lists can exceed a phone's texture limit. Only reduce the preview.
                Bitmap previewImage;
                if (image.getHeight() > 4096) {
                    previewImage = Bitmap.createScaledBitmap(image, image.getWidth() * 4096 / image.getHeight(), 4096, true);
                } else previewImage = image;
                a.runOnUiThread(() -> {
                    if (a.isDestroyed()) return;
                    ImageView preview = new ImageView(a);
                    preview.setImageBitmap(previewImage);
                    preview.setAdjustViewBounds(true);
                    preview.setContentDescription(qr ? "Deck QR code" : "Deck image");
                    ScrollView scroll = new ScrollView(a);
                    scroll.addView(preview, -1, -2);
                    a.alert(qr ? "QR · Main and resources" : "Image · Main deck")
                        .setView(scroll).setNegativeButton("Close", null)
                        .setNeutralButton("Save", (d, i) -> exportPng(a, image, false))
                        .setPositiveButton("Share", (d, i) -> exportPng(a, image, true)).show();
                });
            } catch (Exception e) { error(a, e); }
        });
    }

    // A dismissed preview never needs a file. Encode the original bitmap once
    // on demand and keep its unique URI valid for the picker or receiving app.
    private static void exportPng(MainActivity a, Bitmap image, boolean sharing) {
        worker.execute(() -> {
            File file = cacheFile(a, "png");
            try (OutputStream out = new FileOutputStream(file)) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Could not encode PNG.");
            } catch (IOException e) { error(a, e); return; }
            a.runOnUiThread(() -> {
                if (a.isDestroyed() || a.isFinishing()) return;
                if (!sharing) { save(a, file, "image/png"); return; }
                Uri uri = new Uri.Builder().scheme("content").authority(ExchangeProvider.AUTHORITY)
                        .appendPath(file.getName()).build();
                Intent intent = new Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("Deck", uri));
                share(a, intent);
            });
        });
    }

    private static Bitmap qrBitmap(String grid, int pixels) {
        int width = (int)Math.sqrt(grid.length());
        int scale = pixels / (width + 8);
        int size = scale * (width + 8);
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(Color.WHITE);
        drawModules(canvas, grid, width, scale, 4 * scale, 4 * scale);
        return image;
    }

    private static void drawModules(Canvas canvas, String grid, int width, int scale, int left, int top) {
        Paint ink = new Paint();
        ink.setColor(Color.BLACK);
        for (int i = 0; i < grid.length(); i++) {
            if (grid.charAt(i) == '0') continue;
            int x = left + i % width * scale, y = top + i / width * scale;
            canvas.drawRect(x, y, x + scale, y + scale, ink);
        }
    }

    /** Draw in desktop poster coordinates except for the integer-pixel QR modules. */
    private static final class Poster {
        private static final int WIDTH = 1200, HEADER = 428, ROW = 646, FOOTER = 464;
        private static final float SCALE = WIDTH / 2160f;
        private static final int BG = 0xff0d131e, PANEL = 0xff1e2c40, ACCENT = 0xff96cdff,
                MUTED = 0xffb6c8df, INK = 0xfff7faff;
        private final MainActivity owner;
        private final Typeface heading;
        private final Canvas canvas = new Canvas();
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

        Poster(MainActivity owner) {
            this.owner = owner;
            heading = Typeface.createFromAsset(owner.getAssets(), "quicksand-bold.ttf");
        }

        Bitmap draw(JSONObject data) throws Exception {
            JSONArray cards = data.getJSONArray("cards");
            int bottom = HEADER + (cards.length() + 4) / 5 * ROW;
            Bitmap image = Bitmap.createBitmap(WIDTH, Math.round((bottom + FOOTER) * SCALE), Bitmap.Config.ARGB_8888);
            canvas.setBitmap(image);
            canvas.drawColor(BG);
            canvas.save();
            canvas.scale(SCALE, SCALE);
            header(data);
            for (int i = 0; i < cards.length(); i++) {
                int cols = Math.min(5, cards.length() - i / 5 * 5);
                float x = 72 + ((5 - cols) / 2f + i % 5) * 409;
                card(cards.getJSONObject(i), x, HEADER + i / 5 * ROW);
            }
            curve(data, bottom);
            canvas.restore();
            String grid = data.optString("grid");
            if (!grid.isEmpty()) {
                int width = (int)Math.sqrt(grid.length()), size = Math.round(392 * SCALE);
                int scale = size / (width + 8), pad = (size - width * scale) / 2;
                int x = Math.round(1696 * SCALE), y = Math.round((bottom + 38) * SCALE);
                brush.setColor(Color.WHITE);
                canvas.drawRoundRect(x, y, x + size, y + size, 10, 10, brush);
                drawModules(canvas, grid, width, scale, x + pad, y + pad);
            }
            return image;
        }

        private Bitmap art(String key, int sample) {
            if (key.isEmpty()) return null;
            try (InputStream stream = owner.artStream(key)) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                return BitmapFactory.decodeStream(stream, null, opts);
            } catch (IOException missing) { return null; }
        }

        // Size by cap height so Quicksand and system labels can share the same grid.
        private float line(String value, float x, float y, float width, float cap, int color, boolean centered) {
            text.setTypeface(Typeface.DEFAULT_BOLD);
            text.setTextSize(cap / .71f);
            text.setColor(color);
            float natural = text.measureText(value);
            // Leave room for glyph advances to round at the new size, especially on alt IDs.
            if (natural > width) text.setTextSize(text.getTextSize() * Math.max(.4f, (width - 4) / natural));
            String label = TextUtils.ellipsize(value, text, width, TextUtils.TruncateAt.END).toString();
            float measured = text.measureText(label);
            canvas.drawText(label, centered ? x - measured / 2 : x, y + text.getTextSize() * .355f, text);
            return measured;
        }

        private int color(String name) {
            switch (name) {
                case "BLUE": return 0xff3b7be8;
                case "GREEN": return 0xff2e9e5b;
                case "RED": return 0xffd9443b;
                case "PURPLE": return 0xffa36dee;
                case "WHITE": return 0xffd9dde6;
                default: return 0xff7a8296;
            }
        }

        private String countLabel(int total) {
            return total + (total == 1 ? " card" : " cards");
        }

        // Follow the library's focal strip (src/art.rs). The pilot or unit can
        // be high on one printing and close to the middle on another.
        private static float coverCenter(Bitmap image) {
            int w = image.getWidth(), h = image.getHeight();
            if (w < 200 || h < 200) return .30f;
            int[] rows = new int[2 * w], detail = new int[102];
            for (int y = 19; y < detail.length; y++) {
                image.getPixels(rows, 0, w, 0, y * h / 200, w, 2);
                for (int region = 36; region < 164; region += 32) {
                    int sum = 0;
                    for (int col = region; col < region + 32; col++) {
                        int x = col * w / 200;
                        for (int shift = 0; shift <= 16; shift += 8) {
                            int value = (rows[x] >> shift) & 255;
                            sum += Math.abs(value - ((rows[x + 1] >> shift) & 255))
                                    + Math.abs(value - ((rows[x + w] >> shift) & 255));
                        }
                    }
                    detail[y] = Math.max(detail[y], sum);
                }
            }
            int best = 0, center = 30;
            for (int percent = 18; percent <= 42; percent++) {
                int score = 0;
                for (int dy = -17; dy <= 17; dy++) score += detail[2 * percent + dy] * (18 - Math.abs(dy));
                score *= 118 - percent;
                if (score > best) { best = score; center = percent; }
            }
            return center / 100f;
        }

        private void header(JSONObject data) throws Exception {
            brush.setColor(0xff172538);
            canvas.drawRect(0, 0, 2160, HEADER, brush);
            Bitmap cover = art(data.optString("cover"), 1);
            if (cover != null) {
                int w = cover.getWidth(), h = cover.getHeight();
                int height = Math.min(h, Math.max(1, Math.round(.76f * w * HEADER / 1480)));
                int top = Math.max(0, Math.min(h - height, Math.round(coverCenter(cover) * h - height / 2f)));
                Rect src = new Rect((int)(w * .17f), top, Math.round(w * .93f), top + height);
                canvas.drawBitmap(cover, src, new Rect(680, 0, 2160, HEADER), brush);
                cover.recycle();
                brush.setShader(new LinearGradient(680, 0, 1820, 0,
                        new int[]{0xff172538, 0x8c172538, 0x00172538}, new float[]{0, 800f/1140, 1}, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, 2160, HEADER, brush);
            }
            brush.setShader(new LinearGradient(0, 90, 0, HEADER, 0x000d131e, BG, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, 2160, HEADER, brush);
            brush.setShader(null);
            brush.setColor(ACCENT);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(7);
            canvas.drawCircle(102, 92, 19, brush);
            canvas.drawLines(new float[]{72,92,81,92, 123,92,132,92, 102,62,102,71, 102,113,102,122}, brush);
            brush.setStyle(Paint.Style.FILL);
            canvas.drawCircle(102, 92, 7, brush);
            float split = 154 + line("LOCK ON", 154, 92, 260, 34, ACCENT, false) + 32;
            brush.setColor(0xff54657b);
            canvas.drawRect(split, 72, split + 3, 112, brush);
            line("DECK LIST", split + 35, 92, 300, 34, MUTED, false);

            String name = data.getString("name").replace('\n', ' ').replace('\r', ' ');
            text.setTypeface(heading);
            text.setColor(INK);
            text.setTextSize(156);
            float natural = text.measureText(name);
            if (natural > 1400) text.setTextSize(Math.max(78, 156 * 1394 / natural));
            name = TextUtils.ellipsize(name, text, 1400, TextUtils.TruncateAt.END).toString();
            Rect bounds = new Rect();
            text.getTextBounds(name, 0, name.length(), bounds);
            canvas.drawText(name, 72, 209 - bounds.exactCenterY(), text);

            JSONArray colors = data.getJSONArray("colors");
            float x = 72;
            for (int i = 0; i < colors.length(); i++, x += 58) {
                brush.setColor(color(colors.getString(i)));
                canvas.drawCircle(x + 22, 334, 22, brush);
            }
            if (colors.length() > 0) x += 16;
            x += line(countLabel(data.getInt("total")), x, 334, 300, 38, INK, false);
            JSONArray types = data.getJSONArray("types");
            if (types.length() > 0) {
                brush.setColor(0xff54657b);
                canvas.drawRect(x + 32, 309, x + 35, 359, brush);
                x += 67;
                StringBuilder list = new StringBuilder();
                for (int i = 0; i < types.length(); i++) {
                    if (i != 0) list.append("   ");
                    list.append(types.getString(i));
                }
                line(list.toString(), x, 334, 1650 - x, 38, 0xffd5e5f7, false);
            }
        }

        private void card(JSONObject card, float x, float y) throws Exception {
            Bitmap face = art(card.optString("art"), 2);
            RectF frame = new RectF(x, y, x + 380, y + 531);
            brush.setColor(PANEL);
            if (face != null) {
                BitmapShader shader = new BitmapShader(face, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix fit = new Matrix();
                fit.setRectToRect(new RectF(0, 0, face.getWidth(), face.getHeight()), frame, Matrix.ScaleToFit.FILL);
                shader.setLocalMatrix(fit);
                brush.setShader(shader);
                canvas.drawRoundRect(frame, 18, 18, brush);
                brush.setShader(null);
                face.recycle();
            } else {
                canvas.drawRoundRect(frame, 18, 18, brush);
                String name = card.optString("name");
                text.setTypeface(heading);
                text.setTextSize(46);
                text.setColor(INK);
                StaticLayout lines = StaticLayout.Builder.obtain(name, 0, name.length(), text, 332)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                        .setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).build();
                canvas.save();
                canvas.translate(x + 24, frame.centerY() - lines.getHeight() / 2f);
                lines.draw(canvas);
                canvas.restore();
            }
            canvas.drawRoundRect(x, y + 543, x + 380, y + 615, 14, 14, brush);
            brush.setColor(ACCENT);
            canvas.drawRoundRect(x, y + 543, x + 98, y + 615, 14, 14, brush);
            line(card.getInt("qty") + "×", x + 49, y + 579, 84, 42, BG, true);
            line(card.getString("printing"), x + 239, y + 579, 258, 33, INK, true);
        }

        private void curve(JSONObject data, int y) throws Exception {
            brush.setColor(0xff344358);
            canvas.drawRect(72, y + 4, 2088, y + 7, brush);
            JSONArray levels = data.getJSONArray("levels");
            if (levels.length() == 0) {
                line("Main deck", 72, y + 101, 1200, 46, INK, false);
                line("Level data unavailable", 72, y + 208, 1200, 38, MUTED, false);
                return;
            }
            line("Level curve", 72, y + 101, 1200, 46, INK, false);
            int max = 1;
            for (int i = 0; i < levels.length(); i++) max = Math.max(max, levels.getJSONArray(i).getInt(1));
            brush.setColor(0xff54657b);
            canvas.drawRect(72, y + 340, 1600, y + 343, brush);
            float step = 1528f / levels.length(), half = Math.min(57, step * .3f);
            for (int i = 0; i < levels.length(); i++) {
                JSONArray bin = levels.getJSONArray(i);
                int count = bin.getInt(1);
                float x = 72 + (i + .5f) * step, base = y + 340, top = base - Math.max(2, 128f * count / max);
                if (count > 0) {
                    brush.setColor(ACCENT);
                    float r = Math.min(10, (base - top) / 2);
                    canvas.drawRoundRect(x - half, top, x + half, base, r, r, brush);
                    canvas.drawRect(x - half, base - r, x + half, base, brush);
                    line(String.valueOf(count), x, top - 36, step - 8, 34, INK, true);
                }
                line("Lv. " + bin.getInt(0), x, y + 390, step - 8, 30, MUTED, true);
            }
        }
    }
}
