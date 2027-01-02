package com.fongmi.android.tv.ui.dialog;

import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogHomeFuncBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * 首页功能按钮的显示开关：确定键切换某一项，立即保存并刷新首页。
 */
public class HomeFuncDialog extends BaseAlertDialog {

    private static final String[] KEYS = {"live", "search", "keep", "push", "setting"};
    private static final int[] LABELS = {R.string.home_live, R.string.home_search, R.string.home_keep, R.string.home_push, R.string.home_setting};

    private DialogHomeFuncBinding binding;
    private Runnable callback;

    public static void show(FragmentActivity activity, Runnable callback) {
        HomeFuncDialog dialog = new HomeFuncDialog();
        dialog.callback = callback;
        dialog.show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogHomeFuncBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        for (int i = 0; i < KEYS.length; i++) binding.list.addView(createRow(KEYS[i], LABELS[i]));
        refresh();
    }

    private LinearLayout createRow(String key, int label) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.selector_item);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        int padding = ResUtil.dp2px(12);
        row.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = ResUtil.dp2px(8);
        row.setLayoutParams(params);
        TextView name = new TextView(requireContext());
        name.setText(label);
        name.setTextColor(0xFFFFFFFF);
        name.setTextSize(18f);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView value = new TextView(requireContext());
        value.setTextSize(18f);
        value.setTextColor(0xFFFFFFFF);
        value.setGravity(Gravity.END);
        value.setTag(key);
        row.addView(name);
        row.addView(value);
        row.setOnClickListener(view -> toggle(key));
        return row;
    }

    private void toggle(String key) {
        boolean enabled = Setting.isHomeFunc(key);
        StringBuilder sb = new StringBuilder();
        for (String item : KEYS) {
            boolean on = item.equals(key) ? !enabled : Setting.isHomeFunc(item);
            if (!on) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(item);
        }
        Setting.putHomeFuncs(sb.toString());
        if (callback != null) callback.run();
        refresh();
    }

    private void refresh() {
        for (int i = 0; i < binding.list.getChildCount(); i++) {
            LinearLayout row = (LinearLayout) binding.list.getChildAt(i);
            TextView value = (TextView) row.getChildAt(1);
            value.setText(getString(Setting.isHomeFunc((String) value.getTag()) ? R.string.setting_on : R.string.setting_off));
        }
        if (binding.list.getChildCount() > 0) binding.list.getChildAt(0).requestFocus();
    }

    @Override
    public void onStart() {
        super.onStart();
        setWidth(0.42f);
    }
}
