package com.fongmi.android.tv.ui.dialog;

import android.widget.GridLayout;
import android.widget.ImageView;

import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogWallPickerBinding;
import com.fongmi.android.tv.event.ConfigEvent;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * 电视背景图选择器：把 drawable-nodpi/wallpaper_*.webp 全部铺成网格，选中后立即切换。
 */
public class WallPickerDialog extends BaseAlertDialog {

    private static final int COLUMNS = 5;

    private DialogWallPickerBinding binding;
    private Runnable callback;

    public static void show(FragmentActivity activity, Runnable callback) {
        WallPickerDialog dialog = new WallPickerDialog();
        dialog.callback = callback;
        dialog.show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogWallPickerBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return builder().setView(getBinding().getRoot());
    }

    @Override
    protected void initView() {
        int gap = ResUtil.dp2px(6);
        int content = (int) (ResUtil.getScreenWidth() * 0.8f) - ResUtil.dp2px(48);
        int width = (content - gap * 2 * COLUMNS) / COLUMNS;
        int height = width * 9 / 16;
        binding.scroll.getLayoutParams().height = (int) (ResUtil.getScreenHeight() * 0.62f);
        int[] ids = Setting.getWallImageIds();
        int focus = 0;
        for (int i = 0; i < ids.length; i++) {
            binding.grid.addView(createItem(ids[i], width, height, gap));
            if (isCurrent(ids[i])) focus = i;
        }
        binding.grid.getChildAt(focus).requestFocus();
    }

    private boolean isCurrent(int wall) {
        return Setting.getWall() == wall && Setting.getWallType() == 0;
    }

    private ImageView createItem(int wall, int width, int height, int gap) {
        ImageView image = new ImageView(requireContext());
        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.width = width;
        params.height = height;
        params.setMargins(gap, gap, gap, gap);
        image.setLayoutParams(params);
        image.setPadding(ResUtil.dp2px(3), ResUtil.dp2px(3), ResUtil.dp2px(3), ResUtil.dp2px(3));
        image.setBackgroundResource(R.drawable.selector_item);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImageResource(Setting.getBuiltInWallRes(wall));
        image.setFocusable(true);
        image.setFocusableInTouchMode(true);
        image.setSelected(isCurrent(wall));
        image.setOnFocusChangeListener((view, focused) -> view.animate().scaleX(focused ? 1.08f : 1f).scaleY(focused ? 1.08f : 1f).setDuration(150).start());
        image.setOnClickListener(view -> onSelect(wall));
        return image;
    }

    private void onSelect(int wall) {
        Setting.putWall(wall);
        Setting.putWallType(0);
        ConfigEvent.wall();
        if (callback != null) callback.run();
        dismiss();
    }

    @Override
    public void onStart() {
        super.onStart();
        setWidth(0.8f);
    }
}
