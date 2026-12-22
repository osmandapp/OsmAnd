package net.osmand.plus.configmap.tracks.viewholders;

import static net.osmand.plus.settings.enums.TracksSortMode.*;
import static net.osmand.plus.track.fragments.TrackAppearanceFragment.getTrackIcon;
import static net.osmand.plus.utils.ColorUtilities.getSecondaryTextColor;
import static net.osmand.shared.gpx.GpxParameter.COLOR;
import static net.osmand.shared.gpx.GpxParameter.FILE_CREATION_TIME;
import static net.osmand.shared.gpx.GpxParameter.NEAREST_CITY_NAME;
import static net.osmand.shared.gpx.GpxParameter.SHOW_ARROWS;
import static net.osmand.shared.gpx.GpxParameter.WIDTH;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.ShapeAppearanceModel;

import net.osmand.data.LatLon;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.configmap.tracks.TrackSortModesHelper;
import net.osmand.shared.gpx.TrackItem;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.myplaces.tracks.MapDrawParams;
import net.osmand.plus.myplaces.tracks.TrackPreviews;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.enums.TracksSortMode;
import net.osmand.plus.track.GpxAppearanceAdapter;
import net.osmand.shared.gpx.data.TrackFolder;
import net.osmand.plus.track.helpers.GpxAppearanceHelper;
import net.osmand.plus.track.helpers.GpxUiHelper;
import net.osmand.shared.gpx.GpxDbHelper;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.FontCache;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.utils.UpdateLocationUtils;
import net.osmand.plus.utils.UpdateLocationUtils.UpdateLocationInfo;
import net.osmand.plus.utils.UpdateLocationUtils.UpdateLocationViewCache;
import net.osmand.plus.widgets.style.CustomTypefaceSpan;
import net.osmand.plus.widgets.ui.FittingRowLayout;
import net.osmand.plus.widgets.ui.SegmentedList;
import net.osmand.shared.data.KLatLon;
import net.osmand.shared.gpx.GpxDataItem;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.shared.io.KFile;
import net.osmand.util.Algorithms;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Set;

public class TrackViewHolder extends RecyclerView.ViewHolder {

	private final OsmandApplication app;
	private final OsmandSettings settings;
	private final GpxDbHelper gpxDbHelper;

	private final UpdateLocationViewCache locationViewCache;
	private final TrackSelectionListener listener;
	private final boolean nightMode;

	private final TextView title;
	private final TextView description;
	@Nullable
	private final ImageView imageView;
	private final CompoundButton checkbox;
	private final View menuButton;
	@Nullable
	private final View divider;
	private final ImageView directionIcon;
	@Nullable
	private final ShapeableImageView mapImage;
	@Nullable
	private final ImageView visibilityButton;
	@Nullable
	private final View visibleBadge;
	@Nullable
	private final FittingRowLayout statsContainer;

	public TrackViewHolder(@NonNull View itemView, @Nullable TrackSelectionListener listener,
	                       @NonNull UpdateLocationViewCache viewCache, boolean nightMode) {
		super(itemView);
		this.app = (OsmandApplication) itemView.getContext().getApplicationContext();
		this.settings = app.getSettings();
		this.gpxDbHelper = app.getGpxDbHelper();
		this.locationViewCache = viewCache;
		this.listener = listener;
		this.nightMode = nightMode;

		title = itemView.findViewById(R.id.title);
		description = itemView.findViewById(R.id.description);
		directionIcon = itemView.findViewById(R.id.direction_icon);
		checkbox = itemView.findViewById(R.id.checkbox);
		menuButton = itemView.findViewById(R.id.menu_button);
		imageView = itemView.findViewById(R.id.icon);
		divider = itemView.findViewById(R.id.divider);
		mapImage = itemView.findViewById(R.id.map_image);
		visibilityButton = itemView.findViewById(R.id.visibility_button);
		visibleBadge = itemView.findViewById(R.id.visible_badge);
		statsContainer = itemView.findViewById(R.id.stats_container);
	}

	/** a row with a map preview, small or large: its own layout with the stats in a separate line */
	private boolean hasPreview() {
		return mapImage != null;
	}

	private boolean isCard() {
		return visibilityButton != null;
	}

	/**
	 * Rows with previews form a group of Material 3 segments: large corners at the ends of the group,
	 * small ones inside and a thin gap between the rows.
	 */
	public void bindSegment(boolean first, boolean last) {
		if (mapImage == null) {
			return;
		}
		Resources resources = app.getResources();
		int count = first && last ? 1 : 3;
		itemView.setBackgroundResource(SegmentedList.backgroundFor(first ? 0 : last ? count - 1 : 1, count));

		ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) itemView.getLayoutParams();
		params.topMargin = first ? 0 : resources.getDimensionPixelSize(R.dimen.ui_segment_gap);
		itemView.setLayoutParams(params);

		float large = resources.getDimension(R.dimen.ui_corner_radius_large);
		float small = resources.getDimension(R.dimen.ui_corner_radius_small);
		ShapeAppearanceModel.Builder shape = ShapeAppearanceModel.builder();
		if (isCard()) {
			float top = first ? large : small;
			shape.setTopLeftCornerSize(top).setTopRightCornerSize(top);
		} else {
			shape.setAllCornerSizes(resources.getDimension(R.dimen.content_padding_half));
		}
		mapImage.setShapeAppearanceModel(shape.build());
	}

	public void bindPreview(@NonNull TrackItem trackItem, @Nullable TrackPreviews previews, @Nullable MapDrawParams params) {
		if (mapImage == null) {
			return;
		}
		KFile file = trackItem.getFile();
		Bitmap bitmap = null;
		if (previews != null && params != null && file != null) {
			bitmap = previews.getPreview(new File(file.absolutePath()), trackItem.getDataItem(), params);
		}
		if (bitmap != null) {
			mapImage.setImageBitmap(bitmap);
		} else {
			mapImage.setImageDrawable(new ColorDrawable(ColorUtilities.getColor(app,
					nightMode ? R.color.surface_container_highest_dark : R.color.surface_container_highest_light)));
		}
	}

	public void bindView(@NonNull TracksSortMode sortMode, @NonNull TrackItem trackItem,
	                     boolean showDivider, boolean shouldShowFolder, boolean selectionMode) {
		bindView(sortMode, trackItem, showDivider, shouldShowFolder, selectionMode, false);
	}

	public void bindView(@NonNull TracksSortMode sortMode, @NonNull TrackItem trackItem,
	                     boolean showDivider, boolean shouldShowFolder, boolean selectionMode, boolean hideOptionsButton) {
		title.setText(trackItem.getName());

		boolean selected = listener != null && listener.isTrackItemSelected(trackItem);
		checkbox.setChecked(selected);
		UiUtilities.setupCompoundButton(nightMode, ColorUtilities.getActiveColor(app, nightMode), checkbox);
		AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.checkbox_container), selectionMode);
		AndroidUiHelper.updateVisibility(menuButton, !selectionMode && !hideOptionsButton);

		if (imageView != null) {
			int margin = app.getResources().getDimensionPixelSize(R.dimen.content_padding);
			ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) imageView.getLayoutParams();
			AndroidUtils.setMargins(params, margin, 0, selectionMode ? 0 : margin, 0);
		}

		itemView.setOnClickListener(v -> {
			if (listener != null) {
				listener.onTrackItemsSelected(Collections.singleton(trackItem), !selected);
			}
		});
		menuButton.setOnClickListener(v -> {
			if (listener != null) {
				listener.onTrackItemOptionsSelected(v, trackItem);
			}
		});
		itemView.setOnLongClickListener(view -> {
			if (listener != null) {
				listener.onTrackItemLongClick(view, trackItem);
			}
			return true;
		});
		bindInfoRow(sortMode, trackItem, shouldShowFolder);
		AndroidUiHelper.updateVisibility(divider, showDivider);
		if (hasPreview()) {
			boolean visible = app.getSelectedGpxHelper().getSelectedFileByPath(trackItem.getPath()) != null;
			AndroidUiHelper.updateVisibility(visibleBadge, visible);
			if (!isCard()) {
				// the menu button has its own space at the end, without it the text would touch the edge
				boolean menuVisible = menuButton.getVisibility() == View.VISIBLE;
				int endPadding = menuVisible ? 0 : app.getResources().getDimensionPixelSize(R.dimen.content_padding);
				itemView.setPaddingRelative(itemView.getPaddingStart(), itemView.getPaddingTop(), endPadding, itemView.getPaddingBottom());
			}
			bindVisibilityButton(trackItem, visible, selectionMode || hideOptionsButton);
		}
	}

	private void bindVisibilityButton(@NonNull TrackItem trackItem, boolean visible, boolean hidden) {
		if (visibilityButton == null) {
			return;
		}
		AndroidUiHelper.updateVisibility(visibilityButton, !hidden && listener != null);
		visibilityButton.setSelected(visible);
		visibilityButton.setImageDrawable(visible
				? app.getUIUtilities().getPaintedIcon(R.drawable.ic_show_on_map, Color.WHITE)
				: app.getUIUtilities().getIcon(R.drawable.ic_show_on_map_outlined, ColorUtilities.getDefaultIconColorId(nightMode)));
		visibilityButton.setContentDescription(app.getString(visible
				? R.string.shared_string_hide : R.string.shared_string_show_on_map));
		visibilityButton.setOnClickListener(v -> {
			if (listener != null) {
				listener.onTrackItemVisibilityChanged(trackItem, !visible);
			}
		});
	}

	public void bindInfoRow(@NonNull TracksSortMode sortMode, @NonNull TrackItem trackItem, boolean shouldShowFolder) {
		KFile file = trackItem.getFile();
		GpxDataItem item = trackItem.getDataItem();
		if (item != null) {
			bindInfoRow(sortMode, trackItem, item, shouldShowFolder);
		} else if (file != null) {
			item = gpxDbHelper.getItem(file, trackItem::setDataItem);
			if (item != null) {
				trackItem.setDataItem(item);
				bindInfoRow(sortMode, trackItem, item, shouldShowFolder);
			}
		} else if (trackItem.isShowCurrentTrack()) {
			String width = settings.CURRENT_TRACK_WIDTH.get();
			boolean showArrows = settings.CURRENT_TRACK_SHOW_ARROWS.get();
			int color = settings.CURRENT_TRACK_COLOR.get();
			setupIcon(color, width, showArrows);

			SelectedGpxFile selectedGpxFile = app.getSavingTrackHelper().getCurrentTrack();
			GpxTrackAnalysis analysis = selectedGpxFile.getTrackSummaryAnalysis(app);
			buildDescriptionRow(sortMode, trackItem, analysis, null, shouldShowFolder);
		}
	}

	public void bindInfoRow(@NonNull TracksSortMode sortMode, @NonNull TrackItem trackItem,
	                        @NonNull GpxDataItem dataItem, boolean shouldShowFolder) {
		setupIcon(dataItem);
		GpxTrackAnalysis analysis = dataItem.getAnalysis();
		String cityName = dataItem.getParameter(NEAREST_CITY_NAME);
		buildDescriptionRow(sortMode, trackItem, analysis, cityName, shouldShowFolder);
	}

	private void buildDescriptionRow(@NonNull TracksSortMode sortMode, @NonNull TrackItem trackItem,
	                                 @Nullable GpxTrackAnalysis analysis, @Nullable String cityName,
	                                 boolean shouldShowFolder) {
		if (analysis != null && hasPreview()) {
			bindPreviewInfo(sortMode, trackItem, analysis, cityName, shouldShowFolder);
		} else if (analysis != null) {
			SpannableStringBuilder builder = new SpannableStringBuilder();
			if (sortMode == NAME_ASCENDING || sortMode == NAME_DESCENDING) {
				appendNameDescription(builder, trackItem, analysis, shouldShowFolder);
			} else if (sortMode == DATE_ASCENDING || sortMode == DATE_DESCENDING) {
				appendCreationTimeDescription(builder, trackItem, analysis, shouldShowFolder);
			} else if (sortMode == DISTANCE_ASCENDING || sortMode == DISTANCE_DESCENDING) {
				appendDistanceDescription(builder, trackItem, analysis, shouldShowFolder);
			} else if (sortMode == DURATION_ASCENDING || sortMode == DURATION_DESCENDING) {
				appendDurationDescription(builder, trackItem, analysis, shouldShowFolder);
			} else if (isNearestSortMode(sortMode)) {
				appendNearestDescription(builder, sortMode, trackItem, analysis, cityName, shouldShowFolder);
			} else if (sortMode == LAST_MODIFIED) {
				appendLastModifiedDescription(builder, trackItem, analysis, shouldShowFolder);
			}
			description.setText(builder);
		}
		boolean showDirection = isNearestSortMode(sortMode) && analysis != null && analysis.getLatLonStart() != null;
		AndroidUiHelper.updateVisibility(directionIcon, showDirection);
	}

	/**
	 * Rows with previews show the numbers with icons in one line and when and where in another.
	 * Both lines start with the most important value: numbers that do not fit are left out
	 * (see FittingRowLayout), the text line is cut at the end, where the city and the folder are.
	 */
	private void bindPreviewInfo(@NonNull TracksSortMode sortMode, @NonNull TrackItem trackItem,
	                             @NonNull GpxTrackAnalysis analysis, @Nullable String cityName,
	                             boolean shouldShowFolder) {
		List<CharSequence> details = new ArrayList<>();
		KLatLon start = analysis.getLatLonStart();
		if (isNearestSortMode(sortMode) && start != null) {
			LatLon fromLoc = TrackSortModesHelper.getDisplayReferenceLocation(app, sortMode);
			UpdateLocationInfo locationInfo = new UpdateLocationInfo(app, fromLoc, SharedUtil.jLatLon(start));
			details.add(UpdateLocationUtils.getFormattedDistance(app, locationInfo, locationViewCache));
			UpdateLocationUtils.updateDirectionDrawable(app, directionIcon, locationInfo, locationViewCache);
		}
		GpxDataItem dataItem = trackItem.getDataItem();
		long time = dataItem != null && sortMode != LAST_MODIFIED ? dataItem.getParameter(FILE_CREATION_TIME) : -1;
		if (time <= 10) {
			time = trackItem.getLastModified();
		}
		if (time > 0) {
			details.add(DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(time)));
		}
		int waypoints = analysis.getWptPoints();
		if (waypoints > 0) {
			details.add(itemView.getResources().getQuantityString(R.plurals.waypoints_count, waypoints, waypoints));
		}
		if (!Algorithms.isEmpty(cityName) && (isCard() || isNearestSortMode(sortMode))) {
			details.add(cityName);
		}
		KFile file = trackItem.getFile();
		KFile folder = file != null ? file.getParentFile() : null;
		if (shouldShowFolder && folder != null) {
			details.add(folder.name());
		}
		description.setText(TextUtils.join(" · ", details));
		bindStats(sortMode, analysis);
	}

	private void bindStats(@NonNull TracksSortMode sortMode, @NonNull GpxTrackAnalysis analysis) {
		if (statsContainer == null) {
			return;
		}
		statsContainer.removeAllViews();
		// the small row has only the arrows: distance and duration are clear without an icon, uphill and downhill are not
		if (!isCard()) {
			statsContainer.setSeparatorColor(getSecondaryTextColor(app, nightMode));
		}
		addStat(isCard() ? R.drawable.ic_action_distance_16 : 0, OsmAndFormatter.getFormattedDistance(analysis.getTotalDistance(), app));
		if (analysis.isTimeSpecified() && analysis.getDurationInSeconds() > 0) {
			// the value the list is sorted by goes first and always stays visible
			int index = sortMode == DURATION_ASCENDING || sortMode == DURATION_DESCENDING ? 0 : 1;
			addStat(isCard() ? R.drawable.ic_action_time_16 : 0,
					Algorithms.formatDuration(analysis.getDurationInSeconds(), app.accessibilityEnabled()), index);
		}
		if (analysis.hasElevationMetrics() && analysis.getDiffElevationUp() + analysis.getDiffElevationDown() > 0) {
			addStat(isCard() ? R.drawable.ic_action_altitude_ascent_16 : R.drawable.ic_action_ascent_arrow_16,
					OsmAndFormatter.getFormattedAlt(analysis.getDiffElevationUp(), app));
			addStat(isCard() ? R.drawable.ic_action_altitude_descent_16 : R.drawable.ic_action_descent_arrow_16,
					OsmAndFormatter.getFormattedAlt(analysis.getDiffElevationDown(), app));
		}
	}

	private void addStat(int iconId, @NonNull String text) {
		addStat(iconId, text, -1);
	}

	private void addStat(int iconId, @NonNull String text, int index) {
		boolean card = isCard();
		TextView textView = new TextView(itemView.getContext());
		textView.setText(text);
		textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, app.getResources().getDimension(
				card ? R.dimen.default_desc_text_size : R.dimen.track_preview_text_size));
		textView.setTextColor(card ? ColorUtilities.getPrimaryTextColor(app, nightMode) : getSecondaryTextColor(app, nightMode));
		if (card) {
			textView.setTypeface(FontCache.getMediumFont());
		}
		textView.setSingleLine(true);
		textView.setGravity(Gravity.CENTER_VERTICAL);
		if (iconId != 0) {
			textView.setCompoundDrawablesRelativeWithIntrinsicBounds(
					app.getUIUtilities().getIcon(iconId, ColorUtilities.getDefaultIconColorId(nightMode)), null, null, null);
		}
		textView.setCompoundDrawablePadding(AndroidUtils.dpToPx(app, card ? 4 : 2));
		statsContainer.addView(textView, index);
	}

	private boolean isNearestSortMode(@NonNull TracksSortMode sortMode) {
		return sortMode == NEAREST || sortMode == NEAREST_TO_MAP_CENTER;
	}

	private void setupIcon(@NonNull GpxDataItem item) {
		GpxAppearanceHelper helper = new GpxAppearanceHelper(app);
		setupIcon(helper.getParameter(item, COLOR), helper.getParameter(item, WIDTH), helper.requireParameter(item, SHOW_ARROWS));
	}

	private void setupIcon(Integer color, String width, boolean showArrows) {
		color = color != null ? color : GpxAppearanceAdapter.getTrackColor(app);
		if (imageView != null) {
			imageView.setImageDrawable(getTrackIcon(app, width, showArrows, color));
		}
	}

	private void appendNameDescription(@NonNull SpannableStringBuilder builder, @NonNull TrackItem trackItem,
	                                   @NonNull GpxTrackAnalysis analysis, boolean shouldShowFolder) {
		GpxUiHelper.appendTrackShortDescription(app, builder, analysis, trackItem.getFile(), shouldShowFolder);
	}

	private void appendCreationTimeDescription(@NonNull SpannableStringBuilder builder,
	                                           @NonNull TrackItem trackItem,
	                                           @NonNull GpxTrackAnalysis analysis,
	                                           boolean shouldShowFolder) {
		GpxDataItem dataItem = trackItem.getDataItem();
		long creationTime = dataItem != null ? dataItem.getParameter(FILE_CREATION_TIME) : -1;
		if (creationTime > 10) {
			DateFormat format = OsmAndFormatter.getDateFormat(app);
			builder.append(format.format(new Date(creationTime)));
			setupTextSpan(builder);
			builder.append(" | ");
		}
		GpxUiHelper.appendTrackShortDescription(app, builder, analysis, trackItem.getFile(), shouldShowFolder);
	}

	private void appendLastModifiedDescription(@NonNull SpannableStringBuilder builder,
	                                           @NonNull TrackItem trackItem,
	                                           @NonNull GpxTrackAnalysis analysis,
	                                           boolean shouldShowFolder) {
		long lastModified = trackItem.getLastModified();
		if (lastModified > 0) {
			DateFormat format = OsmAndFormatter.getDateFormat(app);
			builder.append(format.format(new Date(lastModified)));
			setupTextSpan(builder);
			builder.append(" | ");
		}
		GpxUiHelper.appendTrackShortDescription(app, builder, analysis, trackItem.getFile(), shouldShowFolder);
	}

	private void appendDistanceDescription(@NonNull SpannableStringBuilder builder, @NonNull TrackItem trackItem,
	                                       @NonNull GpxTrackAnalysis analysis, boolean shouldShowFolder) {
		GpxUiHelper.appendTrackDistance(app, builder, analysis);
		setupTextSpan(builder);

		if (analysis.isTimeSpecified()) {
			builder.append(" • ");
			GpxUiHelper.appendTrackDuration(app, builder, analysis);
		}
		GpxUiHelper.appendTrackPoints(builder, analysis);
		GpxUiHelper.appendTrackFolderName(builder, trackItem.getFile(), shouldShowFolder);
	}

	private void appendDurationDescription(@NonNull SpannableStringBuilder builder, @NonNull TrackItem trackItem,
	                                       @NonNull GpxTrackAnalysis analysis, boolean shouldShowFolder) {
		if (analysis.isTimeSpecified()) {
			GpxUiHelper.appendTrackDuration(app, builder, analysis);
			setupTextSpan(builder);
			builder.append(" • ");
		}
		GpxUiHelper.appendTrackDistance(app, builder, analysis);

		GpxUiHelper.appendTrackPoints(builder, analysis);
		GpxUiHelper.appendTrackFolderName(builder, trackItem.getFile(), shouldShowFolder);
	}

	private void appendNearestDescription(@NonNull SpannableStringBuilder builder,
	                                      @NonNull TracksSortMode sortMode,
										  @NonNull TrackItem trackItem,
	                                      @NonNull GpxTrackAnalysis analysis,
	                                      @Nullable String cityName,
	                                      boolean shouldShowFolder) {
		KLatLon latLon = analysis.getLatLonStart();
		if (latLon != null) {
			LatLon fromLoc = TrackSortModesHelper.getDisplayReferenceLocation(app, sortMode);
			UpdateLocationInfo locationInfo = new UpdateLocationInfo(app, fromLoc, SharedUtil.jLatLon(latLon));
			builder.append(UpdateLocationUtils.getFormattedDistance(app, locationInfo, locationViewCache));

			if (!Algorithms.isEmpty(cityName)) {
				builder.append(", ").append(cityName);
			}
			builder.append(" | ");
			UpdateLocationUtils.updateDirectionDrawable(app, directionIcon, locationInfo, locationViewCache);
		}
		GpxUiHelper.appendTrackShortDescription(app, builder, analysis, trackItem.getFile(), shouldShowFolder);
	}

	private void setupTextSpan(@NonNull SpannableStringBuilder builder) {
		int length = builder.length();
		builder.setSpan(new ForegroundColorSpan(getSecondaryTextColor(app, nightMode)), 0, length, 0);
		builder.setSpan(new CustomTypefaceSpan(FontCache.getMediumFont()), 0, length, 0);
	}

	public interface TrackSelectionListener {
		default boolean isTrackItemSelected(@NonNull TrackItem trackItem) {
			return false;
		}

		default void onTrackItemsSelected(@NonNull Set<TrackItem> trackItems, boolean selected) {

		}

		default void onTrackFolderSelected(@NonNull TrackFolder trackFolder) {

		}

		default void onTrackItemLongClick(@NonNull View view, @NonNull TrackItem trackItem) {

		}

		default void onTrackItemOptionsSelected(@NonNull View view, @NonNull TrackItem trackItem) {

		}

		default void onTrackItemVisibilityChanged(@NonNull TrackItem trackItem, boolean visible) {

		}
	}
}
