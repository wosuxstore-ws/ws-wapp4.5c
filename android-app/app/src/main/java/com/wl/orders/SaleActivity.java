package com.wl.orders;

import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Locale;

public class SaleActivity extends AppCompatActivity {
    private JSONArray items;
    private LinearLayout list;
    private TextView total;
    private Button save;
    private JSONObject stock;   // product id -> pieces in stock, null until loaded

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = column();
        root.setPadding(32, 32, 32, 32);
        root.setFitsSystemWindows(true);
        EditText name = input("Customer name (optional)", InputType.TYPE_CLASS_TEXT, "");
        EditText phone = input("Phone number (optional)", InputType.TYPE_CLASS_PHONE, "");
        root.addView(name);
        root.addView(phone);
        list = column();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        total = new TextView(this);
        total.setTextSize(22);
        root.addView(total);
        save = new Button(this);
        save.setText("Sale");
        save.setOnClickListener(v -> showBill(name.getText().toString().trim(), phone.getText().toString().trim()));
        root.addView(save);
        setContentView(root);
        items = Cart.load(this);
        render();
        loadStock();
    }

    private void loadStock() {
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < items.length(); i++) {
            ids.append(i == 0 ? "" : ",").append(items.optJSONObject(i).optInt("product_id"));
        }
        if (ids.length() == 0) return;
        new QrManager(this, new SessionManager(this).getToken()).stockCount(ids.toString(), new ApiCallback() {
            @Override
            public void onSuccess(JSONObject response) {
                stock = response.optJSONObject("stock");
                if (stock == null) toast(response.optString("message", "Couldn't load stock"));
                render();
            }

            @Override
            public void onError(String message) {
                toast("Couldn't load stock: " + message);
            }
        });
    }

    private int limit(JSONObject line) {
        return stock == null ? Integer.MAX_VALUE : stock.optInt(String.valueOf(line.optInt("product_id")));
    }

    private void warn(TextView text, JSONObject line, boolean show) {
        text.setText("Limit is " + limit(line) + " (in stock)");
        text.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    private void render() {
        list.removeAllViews();
        for (int i = 0; i < items.length(); i++) {
            final int index = i;
            JSONObject line = items.optJSONObject(i);
            TextView title = new TextView(this);
            title.setText(line.optString("name"));
            title.setTextSize(17);
            title.setPadding(0, 32, 0, 0);
            list.addView(title);
            LinearLayout row = new LinearLayout(this);
            EditText price = input("Amount", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    line.optString("price"));
            price.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) { put(line, "price", s.toString()); }
            });
            row.addView(price, new LinearLayout.LayoutParams(0, -2, 1));
            TextView qty = new TextView(this);
            qty.setText(String.valueOf(line.optInt("qty")));
            qty.setTextSize(18);
            qty.setPadding(24, 0, 24, 0);
            TextView over = new TextView(this);
            over.setTextColor(android.graphics.Color.RED);
            warn(over, line, line.optInt("qty") > limit(line));
            row.addView(button("\u2212", () -> step(line, qty, over, -1)));
            row.addView(qty);
            row.addView(button("+", () -> step(line, qty, over, 1)));
            row.addView(button("\u2715", () -> {
                items.remove(index);
                Cart.save(this, items);
                render();
            }));
            list.addView(row);
            list.addView(over);
        }
        showTotal();
    }

    private void step(JSONObject line, TextView qty, TextView over, int by) {
        int max = limit(line);
        int n = line.optInt("qty") + by;
        boolean tooMany = n > max;
        if (tooMany && by > 0) n = max;
        n = Math.max(1, n);
        qty.setText(String.valueOf(n));
        put(line, "qty", n);
        warn(over, line, tooMany);
    }

    private void put(JSONObject line, String key, Object value) {
        try {
            line.put(key, value);
        } catch (JSONException ignored) { }
        Cart.save(this, items);
        showTotal();
    }

    private void showTotal() {
        double sum = 0;
        for (int i = 0; i < items.length(); i++) {
            JSONObject line = items.optJSONObject(i);
            sum += line.optDouble("price", 0) * line.optInt("qty");
        }
        total.setText(String.format(Locale.US, "Total: Rs %.2f", sum));
        save.setEnabled(items.length() > 0);
    }

    /** The bill to check. Nothing is sent to the server until Confirm is tapped. */
    private void showBill(String name, String phone) {
        if (stock == null) {
            toast("Stock not loaded yet");
            loadStock();
            return;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject line = items.optJSONObject(i);
            if (line.optInt("qty") > limit(line)) {
                toast(line.optString("name") + ": limit is " + limit(line));
                return;
            }
            if (!(line.optDouble("price", 0) > 0)) {
                toast("Enter the amount for " + line.optString("name"));
                return;
            }
        }
        ImageView view = new ImageView(this);
        view.setImageBitmap(BillImage.draw(this, items, name, 0));
        view.setAdjustViewBounds(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setView(scroll)
                .setNegativeButton("Back", null)
                .setPositiveButton("Confirm", (dialog, which) -> send(name, phone))
                .show();
    }

    private void send(String name, String phone) {
        JSONObject body = new JSONObject();
        try {
            body.put("name", name).put("phone", phone).put("items", items);
        } catch (JSONException e) {
            return;
        }
        save.setEnabled(false);
        new QrManager(this, new SessionManager(this).getToken()).addSale(body, new ApiCallback() {
            @Override
            public void onSuccess(JSONObject response) {
                toast(response.optString("message"));
                if (response.optBoolean("success")) {
                    Cart.save(SaleActivity.this, new JSONArray());
                    showReceipt(BillImage.draw(SaleActivity.this, items, name, response.optInt("invoice_id")));
                } else {
                    save.setEnabled(true);
                }
            }

            @Override
            public void onError(String message) {
                toast(message);
                save.setEnabled(true);
            }
        });
    }

    private void showReceipt(android.graphics.Bitmap image) {
        ImageView view = new ImageView(this);
        view.setImageBitmap(image);
        view.setAdjustViewBounds(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(view);
        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setView(scroll)
                .setPositiveButton("Share PNG", null)
                .setNeutralButton("Share PDF", null)
                .setNegativeButton("Done", null)
                .setCancelable(false)
                .create();
        dialog.setOnDismissListener(d -> finish());
        dialog.show();
        // set after show() so sharing doesn't close the bill
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> share(image, false));
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> share(image, true));
    }

    private void share(android.graphics.Bitmap image, boolean pdf) {
        java.io.File dir = new java.io.File(getCacheDir(), "bill_photos");
        dir.mkdirs();
        java.io.File file = new java.io.File(dir, "wosux-bill-" + System.currentTimeMillis() + (pdf ? ".pdf" : ".png"));
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
            if (pdf) {
                android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
                android.graphics.pdf.PdfDocument.Page page = doc.startPage(new android.graphics.pdf.PdfDocument.PageInfo
                        .Builder(image.getWidth(), image.getHeight(), 1).create());
                page.getCanvas().drawBitmap(image, 0, 0, null);
                doc.finishPage(page);
                doc.writeTo(out);
                doc.close();
            } else {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (java.io.IOException e) {
            toast("Couldn't create the image");
            return;
        }
        android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                this, getPackageName() + ".fileprovider", file);
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType(pdf ? "application/pdf" : "image/png")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(android.content.ClipData.newRawUri("bill", uri));
        startActivity(android.content.Intent.createChooser(send, "Share bill"));
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private EditText input(String hint, int type, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setText(value);
        return e;
    }

    private Button button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(v -> action.run());
        return b;
    }
}
