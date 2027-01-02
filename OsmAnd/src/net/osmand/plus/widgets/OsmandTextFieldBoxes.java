package net.osmand.plus.widgets;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.plus.R;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.plugins.osmedit.fragments.AdvancedEditPoiFragment;
import net.osmand.plus.utils.UiUtilities;

import org.apache.commons.logging.Log;

import studio.carbonylgroup.textfieldboxes.TextFieldBoxes;

public class OsmandTextFieldBoxes extends TextFieldBoxes {

	@Nullable
	private Integer focusedHelperTextColor;
	private int defaultHelperTextColor;

	public OsmandTextFieldBoxes(Context context) {
		super(context);
	}

	public OsmandTextFieldBoxes(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	public OsmandTextFieldBoxes(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	@Override
	protected void onFinishInflate() {
		super.onFinishInflate();
		editText.setDropDownBackgroundResource(R.drawable.bg_dropdown_menu);
		editText.setOnFocusChangeListener((view, hasFocus) -> {
			setHasFocus(hasFocus);
			if (hasFocus) {
				inputMethodManager.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT);
				performClick();
			}
		});
	}

	public void setFocusedHelperTextColor(@ColorInt int color) {
		defaultHelperTextColor = getHelperTextColor();
		focusedHelperTextColor = color;
	}

	@Override
	public void setHasFocus(boolean hasFocus) {
		super.setHasFocus(hasFocus);
		if (focusedHelperTextColor != null) {
			setHelperTextColor(hasFocus ? focusedHelperTextColor : defaultHelperTextColor);
		}
	}

	public void makeCompactPadding() {
		floatingLabel.setVisibility(View.GONE);
		labelSpace.setVisibility(View.GONE);
		labelSpaceBelow.setVisibility(View.GONE);
		int paddingV = getResources().getDimensionPixelSize(R.dimen.route_info_card_details_margin);
		inputLayout.setPadding(0, paddingV, 0, paddingV);
	}

	public void setGravityFloatingLabel(int gravity) {
		floatingLabel.setGravity(gravity);
	}

	@Override
	public void setLabelText(String labelText) {
		super.setLabelText(labelText);
		floatingLabel.post(() -> {
			if (floatingLabel.getLineCount() > 1) {
				int topPaddingRes = useDenseSpacing
						? R.dimen.favorites_my_places_icon_size
						: R.dimen.list_content_padding_large;
				int topPadding = getResources().getDimensionPixelSize(topPaddingRes);
				inputLayout.setPadding(inputLayout.getPaddingLeft(), topPadding,
						inputLayout.getPaddingRight(), inputLayout.getPaddingBottom());
			}
		});
	}

	public void setClearButton(Drawable clearIcon) {
		showClearButton();
		clearButton.setColorFilter(null);
		clearButton.setImageDrawable(clearIcon);
		clearButton.setContentDescription(getContext().getString(R.string.shared_string_clear));
	}

	private static final Log LOG = PlatformUtil.getLog(AdvancedEditPoiFragment.class);

	public void hideClearButton() {
		AndroidUiHelper.updateVisibility(clearButton, false);
	}

	public void showClearButton() {
		AndroidUiHelper.updateVisibility(clearButton, true);
	}
}