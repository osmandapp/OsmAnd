package net.osmand.plus.track.fragments;

import static net.osmand.plus.utils.OsmAndFormatterParams.NO_TRAILING_ZEROS;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.slider.Slider;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.chooseplan.ChoosePlanFragment;
import net.osmand.plus.chooseplan.OsmAndFeature;
import net.osmand.plus.configmap.ConfigureMapOptionFragment;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.track.GpxSplitType;
import net.osmand.plus.track.TrackDrawInfo;
import net.osmand.plus.track.TrackLabelType;
import net.osmand.plus.track.TrackLabelType.Group;
import net.osmand.plus.track.TrackLabelValues;
import net.osmand.plus.track.TrackMainLabel;
import net.osmand.plus.track.helpers.GpxDisplayGroup;
import net.osmand.plus.track.helpers.GpxDisplayItem;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.widgets.FlowLayout;
import net.osmand.plus.widgets.popup.PopUpMenu;
import net.osmand.plus.widgets.popup.PopUpMenuDisplayData;
import net.osmand.plus.widgets.popup.PopUpMenuItem;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.shared.gpx.primitives.TrkSegment.SegmentSlopeType;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Prototype of OsmAnd#24997 "Interval labels": where the labels go (None / Distance / Time / Uphill / Downhill)
 * and which data the bubble above each label shows. The map previews every change; closing without Apply
 * puts the original split back.
 */
public class TrackLabelsFragment extends ConfigureMapOptionFragment {

	public static final String TAG = TrackLabelsFragment.class.getSimpleName();

	private static final int DEFAULT_DISTANCE_INDEX = 5;
	private static final int DEFAULT_TIME_INDEX = 7;

	private TrackDrawInfo trackDrawInfo;
	private SelectedGpxFile selectedGpxFile;

	private final Map<String, Double> distanceOptions = new LinkedHashMap<>();
	private final Map<String, Integer> timeOptions = new LinkedHashMap<>();

	private GpxSplitType splitType = GpxSplitType.NO_SPLIT;
	private int distanceIndex = DEFAULT_DISTANCE_INDEX;
	private int timeIndex = DEFAULT_TIME_INDEX;
	private final List<TrackLabelType> labels = new ArrayList<>();
	/** The stored uphill / downhill label choice; null keeps the default. */
	@Nullable
	private String mainLabelId;
	private final Runnable fitTrackRunnable = this::fitTrackOnMap;

	private int originalSplitType;
	private double originalSplitInterval;
	@Nullable
	private String originalSplitLabels;
	@Nullable
	private String originalSplitLabelMain;
	private boolean applied;

	private View contentView;
	private DataAdapter dataAdapter;
	private ItemTouchHelper touchHelper;

	@Nullable
	private TrackAppearanceFragment getAppearanceFragment() {
		Fragment target = getTargetFragment();
		return target instanceof TrackAppearanceFragment fragment ? fragment : null;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		TrackAppearanceFragment appearance = getAppearanceFragment();
		if (appearance == null || appearance.getTrackDrawInfo() == null) {
			getParentFragmentManager().popBackStack();
			return;
		}
		trackDrawInfo = appearance.getTrackDrawInfo();
		selectedGpxFile = appearance.getSelectedGpxFile();
		prepareIntervalOptions();

		originalSplitType = trackDrawInfo.getSplitType();
		originalSplitInterval = trackDrawInfo.getSplitInterval();
		originalSplitLabels = trackDrawInfo.getSplitLabels();
		originalSplitLabelMain = trackDrawInfo.getSplitLabelMain();
		mainLabelId = originalSplitLabelMain;

		splitType = GpxSplitType.getSplitTypeByTypeId(originalSplitType);
		if (splitType == GpxSplitType.DISTANCE) {
			distanceIndex = Math.max(0, new ArrayList<>(distanceOptions.values()).indexOf(originalSplitInterval));
		} else if (splitType == GpxSplitType.TIME) {
			timeIndex = Math.max(0, new ArrayList<>(timeOptions.values()).indexOf((int) originalSplitInterval));
		}
		labels.addAll(TrackLabelType.parse(originalSplitLabels));
	}

	@Nullable
	@Override
	protected String getToolbarTitle() {
		return getString(R.string.track_interval_labels);
	}

	@Override
	protected void setupMainContent(@NonNull ViewGroup container) {
		contentView = inflate(R.layout.track_labels_content, container, false);
		container.addView(contentView);


		View selector = contentView.findViewById(R.id.card_selector);
		selector.setOnClickListener(this::showModeMenu);
		TextView title = contentView.findViewById(R.id.card_title);
		title.setText(R.string.track_interval_labels);

		View labelCard = contentView.findViewById(R.id.label_card);
		((TextView) labelCard.findViewById(R.id.card_title)).setText(R.string.track_labels_main);
		labelCard.findViewById(R.id.card_selector).setOnClickListener(this::showMainLabelMenu);

		ViewGroup sliderHolder = contentView.findViewById(R.id.slider_holder);
		View sliderView = inflate(R.layout.track_split_interval, sliderHolder, true);
		// the slider layout is made for a sheet with a description on top: drop that gap under the header row
		ViewGroup sliderRoot = (ViewGroup) sliderHolder.getChildAt(0);
		sliderRoot.getChildAt(1).setVisibility(View.GONE);
		View sliderContainer = sliderRoot.findViewById(R.id.slider_container);
		sliderContainer.setPadding(0, dpToPx(4), 0, 0);
		AndroidUiHelper.setVisibility(View.GONE, sliderView.findViewById(R.id.description),
				sliderView.findViewById(R.id.custom_radio_buttons), sliderView.findViewById(R.id.split_interval_none_descr));
		Slider slider = sliderView.findViewById(R.id.split_slider);
		UiUtilities.setupSlider(slider, nightMode, null, true);
		slider.addOnChangeListener((s, value, fromUser) -> {
			if (fromUser) {
				if (splitType == GpxSplitType.TIME) {
					timeIndex = (int) value;
				} else {
					distanceIndex = (int) value;
				}
				updateSliderTexts();
				applyPreview();
			}
		});

		RecyclerView list = contentView.findViewById(R.id.data_list);
		list.setLayoutManager(new LinearLayoutManager(requireContext()));
		dataAdapter = new DataAdapter();
		list.setAdapter(dataAdapter);
		touchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
			@Override
			public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder from,
			                      @NonNull RecyclerView.ViewHolder to) {
				int fromPosition = from.getBindingAdapterPosition();
				int toPosition = to.getBindingAdapterPosition();
				Collections.swap(labels, fromPosition, toPosition);
				dataAdapter.notifyItemMoved(fromPosition, toPosition);
				return true;
			}

			@Override
			public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
			}

			@Override
			public boolean isLongPressDragEnabled() {
				return false;
			}

			@Override
			public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
				super.clearView(recyclerView, viewHolder);
				applyPreview();
			}
		});
		touchHelper.attachToRecyclerView(list);

		updateContent();
		updateApplyButton(hasChanges());
	}

	/** The panel grows with its content, up to about half of the screen; then it scrolls. */
	private void updatePanelHeight() {
		NestedScrollView scroll = contentView.findViewById(R.id.labels_scroll);
		View child = scroll.getChildAt(0);
		int width = scroll.getWidth() > 0 ? scroll.getWidth() : AndroidUtils.getScreenWidth(requireActivity());
		child.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
		int max = AndroidUtils.getScreenHeight(requireActivity()) / 2;
		int height = Math.min(child.getMeasuredHeight(), max);
		if (scroll.getLayoutParams().height != height) {
			scroll.getLayoutParams().height = height;
			scroll.requestLayout();
		}
	}

	/**
	 * Material 3 standard bottom sheet: 28dp top corners and a tonal surface instead of the old shadow strip;
	 * the title row sits 8dp below the edge, so its text starts 24dp from the top like other M3 sheets.
	 */
	private void setupSheetShape(@NonNull View view) {
		View sheet = view.findViewById(R.id.bottom_container);
		ViewGroup parent = (ViewGroup) sheet.getParent();
		int index = parent.indexOfChild(sheet);
		if (index > 0) {
			parent.getChildAt(index - 1).setVisibility(View.GONE);
		}
		float radius = dpToPx(28);
		android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
		shape.setColor(ColorUtilities.getListBgColor(app, nightMode));
		shape.setCornerRadii(new float[] {radius, radius, radius, radius, 0, 0, 0, 0});
		sheet.setBackground(shape);
		sheet.setElevation(dpToPx(6));
		sheet.setPadding(sheet.getPaddingLeft(), dpToPx(8), sheet.getPaddingRight(), sheet.getPaddingBottom());
		sheet.setClipToOutline(true);
	}

	private static int getWindowY(@NonNull View view) {
		int[] location = new int[2];
		view.getLocationInWindow(location);
		return location[1];
	}

	/** Shows the whole track in the part of the map between the toolbar and the panel. */
	private void fitTrackOnMap() {
		View view = getView();
		MapActivity activity = getMapActivity();
		if (view == null || activity == null || selectedGpxFile == null) {
			return;
		}
		net.osmand.shared.data.KQuadRect rect = selectedGpxFile.getGpxFile().getRect();
		if (rect.getLeft() == 0 && rect.getRight() == 0) {
			return;
		}
		View mapView = activity.getMapView().getView();
		int mapHeight = mapView.getHeight();
		int mapTop = getWindowY(mapView);
		View appbar = view.findViewById(R.id.appbar);
		int top = getWindowY(appbar) + appbar.getHeight() - mapTop;
		int bottom = getWindowY(view.findViewById(R.id.bottom_container)) - mapTop;
		int areaHeight = bottom - top;
		if (areaHeight <= 0 || mapHeight <= 0) {
			return;
		}
		int dy = (top + bottom) / 2 - mapHeight / 2;
		activity.getMapView().fitRectToMap(rect.getLeft(), rect.getRight(), rect.getTop(), rect.getBottom(),
				view.getWidth(), areaHeight, dy);
	}

	private void updateContent() {
		if (contentView == null) {
			return;
		}
		TextView selectorTitle = contentView.findViewById(R.id.card_selector).findViewById(R.id.title);
		selectorTitle.setText(getModeTitle(splitType));

		boolean none = splitType == GpxSplitType.NO_SPLIT;
		boolean interval = splitType == GpxSplitType.DISTANCE || splitType == GpxSplitType.TIME;
		AndroidUiHelper.updateVisibility(contentView.findViewById(R.id.none_description), none);
		AndroidUiHelper.updateVisibility(contentView.findViewById(R.id.slider_holder), interval);
		AndroidUiHelper.updateVisibility(contentView.findViewById(R.id.data_container), !none);
		boolean selectable = TrackMainLabel.isSelectable(splitType);
		AndroidUiHelper.updateVisibility(contentView.findViewById(R.id.label_container), selectable);
		if (selectable) {
			View labelCard = contentView.findViewById(R.id.label_card);
			((TextView) labelCard.findViewById(R.id.card_selector).findViewById(R.id.title)).setText(getMainLabelTitle(getMainLabel()));
		}
		if (interval) {
			Slider slider = contentView.findViewById(R.id.split_slider);
			int size = splitType == GpxSplitType.TIME ? timeOptions.size() : distanceOptions.size();
			slider.setValueFrom(0);
			slider.setValueTo(size - 1);
			slider.setValue(splitType == GpxSplitType.TIME ? timeIndex : distanceIndex);
			updateSliderTexts();
		}
		contentView.post(this::updatePanelHeight);
		if (!none) {
			TrackMainLabel mainLabel = getMainLabel();
			labels.removeIf(type -> !type.isAvailableFor(splitType, mainLabel));
			TextView count = contentView.findViewById(R.id.data_count);
			count.setText(labels.size() + "/" + TrackLabelType.MAX_LABELS);
			TextView description = contentView.findViewById(R.id.data_description);
			description.setText(getString(R.string.track_labels_data_descr, TrackLabelType.MAX_LABELS));
			AndroidUiHelper.updateVisibility(description, labels.isEmpty());
			dataAdapter.notifyDataSetChanged();
			buildGroups();
		}
	}

	private void updateSliderTexts() {
		List<String> names = new ArrayList<>(splitType == GpxSplitType.TIME ? timeOptions.keySet() : distanceOptions.keySet());
		int index = splitType == GpxSplitType.TIME ? timeIndex : distanceIndex;
		((TextView) contentView.findViewById(R.id.split_value_tv)).setText(names.get(index));
		((TextView) contentView.findViewById(R.id.split_value_min)).setText(names.get(0));
		((TextView) contentView.findViewById(R.id.split_value_max)).setText(names.get(names.size() - 1));
	}

	@NonNull
	private String getModeTitle(@NonNull GpxSplitType type) {
		return switch (type) {
			case DISTANCE -> getString(R.string.distance);
			case TIME -> getString(R.string.shared_string_time);
			case UPHILL_DOWNHILL -> getString(R.string.uphill_downhill_split);
			default -> getString(R.string.shared_string_none);
		};
	}

	private void showModeMenu(@NonNull View anchor) {
		GpxTrackAnalysis analysis = getAnalysis();
		List<PopUpMenuItem> items = new ArrayList<>();
		for (GpxSplitType type : new GpxSplitType[] {GpxSplitType.NO_SPLIT, GpxSplitType.DISTANCE,
				GpxSplitType.TIME, GpxSplitType.UPHILL_DOWNHILL}) {
			boolean enabled = analysis == null
					|| type == GpxSplitType.TIME && analysis.isTimeSpecified()
					|| type == GpxSplitType.UPHILL_DOWNHILL && analysis.hasElevationMetrics()
					|| type == GpxSplitType.NO_SPLIT || type == GpxSplitType.DISTANCE;
			items.add(new PopUpMenuItem.Builder(app)
					.setTitle(getModeTitle(type))
					.showTopDivider(type == GpxSplitType.DISTANCE)
					.setTitleColor(enabled ? ColorUtilities.getPrimaryTextColor(app, nightMode)
							: ColorUtilities.getSecondaryTextColor(app, nightMode))
					.setSelected(type == splitType)
					.setTag(enabled ? type : null)
					.create());
		}
		PopUpMenuDisplayData data = new PopUpMenuDisplayData();
		data.anchorView = anchor;
		data.menuItems = items;
		data.nightMode = nightMode;
		data.onItemClickListener = item -> {
			if (item.getTag() instanceof GpxSplitType type && type != splitType) {
				splitType = type;
				updateContent();
				applyPreview();
			}
		};
		PopUpMenu.show(data);
	}

	/** "Number · Slope · Length" from the parts the label shows. */
	@NonNull
	private String getMainLabelTitle(@NonNull TrackMainLabel label) {
		List<String> parts = new ArrayList<>();
		if (label.number) {
			parts.add(getString(R.string.track_label_number));
		}
		if (label.slope) {
			parts.add(getString(R.string.shared_string_slope));
		}
		if (label.length) {
			parts.add(getString(R.string.shared_string_length));
		}
		return android.text.TextUtils.join(" · ", parts);
	}

	@NonNull
	private TrackMainLabel getMainLabel() {
		return TrackMainLabel.resolve(mainLabelId, splitType);
	}

	/** Each choice shows what it gives on the first climb of this very track. */
	private void showMainLabelMenu(@NonNull View anchor) {
		// examples: the first climb and the first flat part of this very track
		TrackLabelValues values = null;
		int climbIndex = -1;
		int flatIndex = -1;
		List<GpxDisplayGroup> groups = selectedGpxFile != null ? selectedGpxFile.getSplitGroups(app) : null;
		if (!Algorithms.isEmpty(groups)) {
			List<GpxDisplayItem> items = groups.get(0).getDisplayItems();
			values = new TrackLabelValues(app, items, null);
			for (int i = 0; i < items.size(); i++) {
				GpxTrackAnalysis analysis = items.get(i).analysis;
				SegmentSlopeType type = analysis != null ? analysis.getSegmentSlopeType() : null;
				if (type == SegmentSlopeType.UPHILL && climbIndex < 0) {
					climbIndex = i;
				} else if (type == SegmentSlopeType.FLAT && flatIndex < 0) {
					flatIndex = i;
				}
			}
		}
		TrackMainLabel selected = getMainLabel();
		List<PopUpMenuItem> items = new ArrayList<>();
		for (TrackMainLabel label : TrackMainLabel.values()) {
			if (!label.isAvailableFor(splitType)) {
				continue;
			}
			List<String> examples = new ArrayList<>();
			if (values != null && climbIndex >= 0) {
				examples.add(values.getMainText(label, climbIndex));
			}
			if (values != null && flatIndex >= 0) {
				examples.add(values.getMainText(label, flatIndex));
			}
			String example = examples.isEmpty() ? null : android.text.TextUtils.join("     ", examples);
			items.add(new PopUpMenuItem.Builder(app)
					.setTitle(getMainLabelTitle(label))
					.setSupportingText(example)
					.setSelected(label == selected)
					.setTag(label)
					.create());
		}
		PopUpMenuDisplayData data = new PopUpMenuDisplayData();
		data.anchorView = anchor;
		data.menuItems = items;
		data.nightMode = nightMode;
		data.onItemClickListener = item -> {
			if (item.getTag() instanceof TrackMainLabel label && label != getMainLabel()) {
				mainLabelId = label.id;
				updateContent();
				applyPreview();
			}
		};
		PopUpMenu.show(data);
	}

	private void buildGroups() {
		LinearLayout container = contentView.findViewById(R.id.groups_container);
		container.removeAllViews();
		GpxTrackAnalysis analysis = getAnalysis();
		addGroup(container, Group.MAIN, getString(R.string.track_labels_available_main), analysis);
		addGroup(container, Group.SENSORS, getString(R.string.external_sensors_plugin_name), analysis);
		addGroup(container, Group.VEHICLE, getString(R.string.obd_plugin_name), analysis);
	}

	private void addGroup(@NonNull LinearLayout container, @NonNull Group group, @NonNull String title,
	                      @Nullable GpxTrackAnalysis analysis) {
		List<TrackLabelType> types = new ArrayList<>();
		for (TrackLabelType type : TrackLabelType.values()) {
			if (type.group == group && type.isAvailableFor(splitType, getMainLabel()) && TrackLabelValues.hasData(app, type, analysis)) {
				types.add(type);
			}
		}
		if (types.isEmpty()) {
			return;
		}
		View divider = new View(requireContext());
		divider.setBackgroundColor(ColorUtilities.getDividerColor(app, nightMode));
		container.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(1)));

		TextView titleView = new TextView(requireContext());
		titleView.setText(title);
		titleView.setTextColor(ColorUtilities.getPrimaryTextColor(app, nightMode));
		titleView.setTextSize(16);
		titleView.setTypeface(net.osmand.plus.utils.FontCache.getMediumFont());
		int padding = dpToPx(16);
		titleView.setPadding(padding, padding, padding, dpToPx(8));
		container.addView(titleView);

		FlowLayout flow = new FlowLayout(requireContext());
		boolean full = labels.size() >= TrackLabelType.MAX_LABELS;
		int spacing = dpToPx(8);
		boolean hasChips = false;
		for (TrackLabelType type : types) {
			if (!labels.contains(type)) {
				flow.addView(createChip(type, full), new FlowLayout.LayoutParams(spacing, spacing));
				hasChips = true;
			}
		}
		if (hasChips) {
			LinearLayout.LayoutParams flowParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			flowParams.setMargins(padding, 0, padding, padding);
			container.addView(flow, flowParams);
		} else {
			titleView.setPadding(padding, padding, padding, padding);
		}
	}

	@NonNull
	private View createChip(@NonNull TrackLabelType type, boolean full) {
		boolean purchased = TrackLabelValues.isPurchased(app, type);
		int activeColor = ColorUtilities.getActiveColor(app, nightMode);

		LinearLayout chip = new LinearLayout(requireContext());
		chip.setOrientation(LinearLayout.HORIZONTAL);
		chip.setGravity(Gravity.CENTER_VERTICAL);
		chip.setBackgroundResource(R.drawable.bg_track_label_chip);
		chip.setPadding(dpToPx(4), dpToPx(4), dpToPx(12), dpToPx(4));

		ImageView plus = new ImageView(requireContext());
		plus.setImageDrawable(purchased
				? getPaintedIcon(R.drawable.ic_action_add, getColor(R.color.color_osm_edit_create))
				: getPaintedIcon(R.drawable.ic_action_lock, activeColor));
		chip.addView(plus, new LinearLayout.LayoutParams(dpToPx(24), dpToPx(24)));

		ImageView icon = new ImageView(requireContext());
		icon.setImageDrawable(getPaintedIcon(type.iconId, activeColor));
		LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dpToPx(20), dpToPx(20));
		iconParams.setMarginStart(dpToPx(6));
		chip.addView(icon, iconParams);

		TextView name = new TextView(requireContext());
		name.setText(type.titleId);
		name.setTextColor(activeColor);
		name.setTextSize(14);
		name.setTypeface(net.osmand.plus.utils.FontCache.getMediumFont());
		LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		nameParams.setMarginStart(dpToPx(6));
		chip.addView(name, nameParams);

		chip.setAlpha(full && purchased ? 0.4f : 1f);
		chip.setOnClickListener(v -> {
			if (!purchased) {
				ChoosePlanFragment.showInstance(requireActivity(), OsmAndFeature.VEHICLE_METRICS);
			} else if (labels.size() < TrackLabelType.MAX_LABELS) {
				labels.add(type);
				updateContent();
				applyPreview();
			}
		});
		return chip;
	}

	@Nullable
	private GpxTrackAnalysis getAnalysis() {
		if (selectedGpxFile == null) {
			return null;
		}
		GpxTrackAnalysis analysis = selectedGpxFile.getAvailableFullTrackAnalysisToDisplay(app);
		if (analysis == null) {
			selectedGpxFile.requestFullTrackAnalysisToDisplay(app);
			analysis = selectedGpxFile.getTrackSummaryAnalysisToDisplay(app);
		}
		return analysis;
	}

	private double getSplitInterval() {
		if (splitType == GpxSplitType.DISTANCE) {
			return new ArrayList<>(distanceOptions.values()).get(distanceIndex);
		} else if (splitType == GpxSplitType.TIME) {
			return new ArrayList<>(timeOptions.values()).get(timeIndex);
		}
		return 0;
	}

	private void applyPreview() {
		trackDrawInfo.setSplitType(splitType.getType());
		trackDrawInfo.setSplitInterval(getSplitInterval());
		trackDrawInfo.setSplitLabels(TrackLabelType.format(labels));
		trackDrawInfo.setSplitLabelMain(getStoredMainLabel());
		TrackAppearanceFragment appearance = getAppearanceFragment();
		if (appearance != null) {
			int timeSplit = new ArrayList<>(timeOptions.values()).get(timeIndex);
			double distanceSplit = new ArrayList<>(distanceOptions.values()).get(distanceIndex);
			appearance.applySplit(splitType, timeSplit, distanceSplit);
		}
		refreshMap();
		updateApplyButton(hasChanges());
	}

	/** Only a non-default uphill / downhill choice is stored. */
	@Nullable
	private String getStoredMainLabel() {
		TrackMainLabel label = getMainLabel();
		return TrackMainLabel.isSelectable(splitType) && label != TrackMainLabel.getDefault(splitType) ? label.id : null;
	}

	private boolean hasChanges() {
		return splitType.getType() != originalSplitType
				|| getSplitInterval() != originalSplitInterval && splitType != GpxSplitType.UPHILL_DOWNHILL
				|| !Objects.equals(Algorithms.emptyIfNull(TrackLabelType.format(labels)), Algorithms.emptyIfNull(originalSplitLabels))
				|| !Objects.equals(Algorithms.emptyIfNull(getStoredMainLabel()), Algorithms.emptyIfNull(originalSplitLabelMain));
	}

	@Override
	protected void resetToDefault() {
		distanceIndex = DEFAULT_DISTANCE_INDEX;
		timeIndex = DEFAULT_TIME_INDEX;
		labels.clear();
		mainLabelId = null;
		updateContent();
		applyPreview();
	}

	@Override
	protected void applyChanges() {
		applied = true;
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		setupSheetShape(view);
		// refit when the panel settles or grows, after the appearance sheet below has moved the map for its own layout
		((View) view.findViewById(R.id.bottom_container).getParent()).addOnLayoutChangeListener((v, l, top, r, b, oldL, oldTop, oldR, oldB) -> {
			if (top != oldTop) {
				v.removeCallbacks(fitTrackRunnable);
				v.postDelayed(fitTrackRunnable, 300);
			}
		});
	}

	@Override
	public void onResume() {
		super.onResume();
		if (trackDrawInfo != null) {
			app.getOsmandMap().getMapLayers().getGpxLayer().setTrackDrawInfo(trackDrawInfo);
		}
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		MapActivity activity = getMapActivity();
		boolean changingConfigurations = activity != null && activity.isChangingConfigurations();
		if (!applied && !changingConfigurations && trackDrawInfo != null) {
			trackDrawInfo.setSplitType(originalSplitType);
			trackDrawInfo.setSplitInterval(originalSplitInterval);
			trackDrawInfo.setSplitLabels(originalSplitLabels);
			trackDrawInfo.setSplitLabelMain(originalSplitLabelMain);
			TrackAppearanceFragment appearance = getAppearanceFragment();
			if (appearance != null) {
				appearance.applySplit(GpxSplitType.getSplitTypeByTypeId(originalSplitType),
						(int) originalSplitInterval, originalSplitInterval);
			}
		}
	}

	private void prepareIntervalOptions() {
		for (int value : new int[] {30, 60, 150, 300, 600, 1500, 3000, 6000, 15000}) {
			double roundedDist = OsmAndFormatter.calculateRoundedDist(value, app);
			distanceOptions.put(OsmAndFormatter.getFormattedDistanceInterval(app, value, NO_TRAILING_ZEROS), roundedDist);
		}
		for (int value : new int[] {15, 30, 60, 120, 150, 300, 600, 900, 1800, 3600}) {
			timeOptions.put(OsmAndFormatter.getFormattedTimeInterval(app, value), value);
		}
	}

	private class DataAdapter extends RecyclerView.Adapter<DataAdapter.Holder> {

		class Holder extends RecyclerView.ViewHolder {
			final ImageView remove;
			final ImageView icon;
			final TextView title;
			final ImageView handle;

			Holder(@NonNull View view) {
				super(view);
				remove = view.findViewById(R.id.remove_button);
				icon = view.findViewById(R.id.icon);
				title = view.findViewById(R.id.title);
				handle = view.findViewById(R.id.move_handle);
			}
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			return new Holder(inflate(R.layout.track_labels_data_item, parent, false));
		}

		@SuppressLint("ClickableViewAccessibility")
		@Override
		public void onBindViewHolder(@NonNull Holder holder, int position) {
			TrackLabelType type = labels.get(position);
			holder.remove.setImageDrawable(getPaintedIcon(R.drawable.ic_action_remove, getColor(R.color.color_osm_edit_delete)));
			holder.icon.setImageDrawable(getPaintedIcon(type.iconId, ColorUtilities.getActiveColor(app, nightMode)));
			holder.title.setText(type.titleId);
			holder.handle.setImageDrawable(getContentIcon(R.drawable.ic_action_item_move));
			holder.remove.setOnClickListener(v -> {
				labels.remove(type);
				updateContent();
				applyPreview();
			});
			holder.handle.setOnTouchListener((v, event) -> {
				if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
					touchHelper.startDrag(holder);
				}
				return false;
			});
		}

		@Override
		public int getItemCount() {
			return labels.size();
		}
	}

	public static void showInstance(@NonNull FragmentManager manager, @NonNull Fragment target) {
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			TrackLabelsFragment fragment = new TrackLabelsFragment();
			fragment.setTargetFragment(target, 0);
			manager.beginTransaction()
					.replace(R.id.fragmentContainer, fragment, TAG)
					.addToBackStack(null)
					.commitAllowingStateLoss();
		}
	}

	@Override
	public String getAnalyticsScreen() {
		return "track_interval_labels";
	}
}
