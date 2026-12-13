package tw.ai_lab.screenshotbatch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 「確認清單並取名」視窗：建立 ZIP 和合併共用。取的名字只用這一次，不存進手機。
 * 由上到下：相簿名稱、照片名稱、＋年月（預設不勾）／相同名稱（預設勾）、照片檔名範例、清單、按鈕。
 */
final class NameDialog {
    static final String TITLE = "確認清單並取名";
    static final String ALBUM_LABEL = "相簿名稱";
    static final String PHOTO_LABEL = "照片名稱";
    static final String MONTH_LABEL = "＋年月";
    static final String SAME_LABEL = "相同名稱";
    static final String EXAMPLE_LABEL = "照片檔名　";
    static final String BACK = "返回清單";
    static final String CREATE = "建立";

    static final String TAG_ALBUM = "name_album";
    static final String TAG_PHOTO = "name_photo";
    static final String TAG_MONTH = "name_month";
    static final String TAG_SAME = "name_same";
    static final String TAG_EXAMPLE = "name_example";

    private NameDialog() {}

    /**
     * @param exampleMonth 範例（第 001 張）勾「＋年月」時會加的年月；null＝那張沒有拍攝時間，不加。
     * @param onBack 按「返回清單」或返回鍵；可為 null。
     */
    static AlertDialog show(Activity activity, List<String> rows, String exampleMonth, String exampleExtension, int digits,
                            Consumer<MetadataOptions> onCreate, Runnable onBack) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 24), dp(activity, 4), dp(activity, 24), dp(activity, 4));

        box.addView(label(activity, ALBUM_LABEL));
        EditText album = input(activity, TAG_ALBUM);
        box.addView(album, wide(activity, 0));
        box.addView(label(activity, PHOTO_LABEL));
        EditText photo = input(activity, TAG_PHOTO);
        box.addView(photo, wide(activity, 0));

        LinearLayout checks = new LinearLayout(activity);
        checks.setOrientation(LinearLayout.HORIZONTAL);
        CheckBox month = check(activity, MONTH_LABEL, TAG_MONTH, false);
        CheckBox same = check(activity, SAME_LABEL, TAG_SAME, true);
        checks.addView(month);
        checks.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1f));
        checks.addView(same);
        box.addView(checks, wide(activity, 8));

        TextView example = new TextView(activity);
        example.setTag(TAG_EXAMPLE);
        example.setTextColor(AppPalette.TEXT);
        example.setTextSize(15);
        example.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        example.setBackground(panel(activity));
        box.addView(example, wide(activity, 8));

        StringBuilder list = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) list.append('\n');
            list.append(String.format(Locale.US, "%03d  %s", i + 1, rows.get(i)));
        }
        TextView listView = new TextView(activity);
        listView.setText(list);
        listView.setTextColor(AppPalette.TEXT);
        listView.setTextSize(14);
        listView.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        listView.setBackground(panel(activity));
        box.addView(listView, wide(activity, 8));

        // 勾「相同名稱」：照片欄變灰鎖住、跟著相簿名稱；取消勾：照片欄空白、灰字「圖知」。
        Runnable updateExample = () -> {
            String name = AlbumName.resolve((same.isChecked() ? album : photo).getText().toString());
            example.setText(EXAMPLE_LABEL + AlbumName.photoFileName(name, month.isChecked() ? exampleMonth : null,
                    1, digits, exampleExtension));
        };
        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (same.isChecked() && s == album.getText()) photo.setText(s.toString());
                updateExample.run();
            }
        };
        album.addTextChangedListener(watcher);
        photo.addTextChangedListener(watcher);
        same.setOnCheckedChangeListener((button, checked) -> {
            photo.setEnabled(!checked);
            photo.setBackground(field(activity, checked));
            photo.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
            photo.setTextColor(checked ? AppPalette.TEXT_MUTED : AppPalette.TEXT);
            photo.setText(checked ? album.getText().toString() : "");
            updateExample.run();
        });
        month.setOnCheckedChangeListener((button, checked) -> updateExample.run());
        photo.setEnabled(false);
        photo.setBackground(field(activity, true));
        photo.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        photo.setTextColor(AppPalette.TEXT_MUTED);
        updateExample.run();

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        AlertDialog.Builder builder = ForceDarkGuard.dialog(activity).setTitle(TITLE).setView(scroll)
                .setNegativeButton(BACK, onBack == null ? null : (d, w) -> onBack.run())
                .setPositiveButton(CREATE, (d, w) -> {
                    MetadataOptions names = new MetadataOptions();
                    names.batchName = album.getText().toString();
                    names.sameName = same.isChecked();
                    names.photoName = names.sameName ? "" : photo.getText().toString();
                    names.withMonth = month.isChecked();
                    onCreate.accept(names);
                });
        if (onBack != null) builder.setOnCancelListener(d -> onBack.run());
        AlertDialog dialog = builder.show();
        Button create = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        create.setTextColor(AppPalette.ON_PRIMARY);
        create.setBackground(new android.graphics.drawable.InsetDrawable(filled(activity), 0, dp(activity, 6), 0, dp(activity, 6)));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(AppPalette.ACCENT);
        return dialog;
    }

    private static TextView label(Activity activity, String text) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextColor(AppPalette.ACCENT);
        view.setTextSize(13);
        view.setPadding(0, dp(activity, 8), 0, 0);
        return view;
    }

    private static EditText input(Activity activity, String tag) {
        EditText input = new EditText(activity);
        input.setTag(tag);
        input.setSingleLine(true);
        input.setHint(AlbumName.DEFAULT_NAME);
        input.setTextColor(AppPalette.TEXT);
        input.setHintTextColor(AppPalette.TEXT_MUTED);
        input.setBackground(field(activity, false));
        input.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        return input;
    }

    private static CheckBox check(Activity activity, String text, String tag, boolean checked) {
        CheckBox box = new CheckBox(activity);
        box.setText(text);
        box.setTag(tag);
        box.setChecked(checked);
        box.setTextColor(AppPalette.TEXT);
        box.setButtonTintList(ColorStateList.valueOf(AppPalette.ACCENT));
        return box;
    }

    /** 有框的輸入欄；locked＝勾了「相同名稱」，灰底灰框。 */
    private static GradientDrawable field(Activity activity, boolean locked) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(locked ? 0xFFEDF0F2 : 0xFFFFFFFF);
        shape.setCornerRadius(dp(activity, 10));
        shape.setStroke(dp(activity, 2), locked ? 0xFFC9D0D6 : AppPalette.ACCENT);
        return shape;
    }

    private static GradientDrawable filled(Activity activity) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(AppPalette.PRIMARY);
        shape.setCornerRadius(dp(activity, 10));
        return shape;
    }

    private static GradientDrawable panel(Activity activity) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(AppPalette.PANEL_ALT);
        shape.setCornerRadius(dp(activity, 10));
        return shape;
    }

    private static LinearLayout.LayoutParams wide(Activity activity, int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(activity, topDp);
        return params;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
