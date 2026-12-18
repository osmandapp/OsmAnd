package net.osmand.plus.track.fragments.controller;

import static net.osmand.shared.gpx.GpxParameter.COLOR;
import static net.osmand.plus.routing.ColoringStyleAlgorithms.isAvailableForDrawingTrack;
import static net.osmand.shared.routing.ColoringType.ATTRIBUTE;
import static net.osmand.shared.routing.ColoringType.TRACK_SOLID;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.snackbar.Snackbar;

import net.osmand.plus.card.base.simple.DescriptionCard;
import net.osmand.plus.card.color.palette.gradient.GradientPaletteController;
import net.osmand.plus.card.color.palette.solid.ColorsPaletteCard;
import net.osmand.plus.card.color.palette.solid.SolidPaletteController;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.base.dialog.DialogManager;
import net.osmand.plus.base.dialog.interfaces.controller.IDialogController;
import net.osmand.plus.card.base.multistate.CardState;
import net.osmand.shared.gpx.ColoringPurpose;
import net.osmand.plus.card.color.ColoringStyle;
import net.osmand.plus.card.color.ColoringStyleCardController;
import net.osmand.plus.card.color.IControlsColorProvider;
import net.osmand.plus.card.color.cstyle.ColoringStyleDetailsCard;
import net.osmand.plus.card.color.cstyle.ColoringStyleDetailsCardController;
import net.osmand.plus.card.color.cstyle.IColoringStyleDetailsController;
import net.osmand.plus.card.color.palette.gradient.GradientColorsPaletteCard;
import net.osmand.plus.chooseplan.PromoBannerCard;
import net.osmand.shared.palette.domain.category.GradientPaletteCategory;
import net.osmand.shared.routing.ColoringType;
import net.osmand.plus.charts.GPXDataSetType;
import net.osmand.plus.track.GpxAppearanceAdapter;
import net.osmand.shared.gpx.GradientScaleType;
import net.osmand.plus.track.TrackDrawInfo;
import net.osmand.shared.gpx.GpxDataItem;
import net.osmand.shared.gpx.GpxDbHelper;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.shared.gpx.enums.GpxLineStyleType;
import net.osmand.util.Algorithms;
import net.osmand.util.CollectionUtils;

import java.util.List;

public class TrackColorController extends ColoringStyleCardController implements IDialogController, IControlsColorProvider {

	private static final String PROCESS_ID = "select_track_color";

	private final SelectedGpxFile selectedGpx;
	private final TrackDrawInfo drawInfo;

	private SolidPaletteController colorsPaletteController;
	private GradientPaletteController gradientPaletteController;
	private IColoringStyleDetailsController coloringStyleDetailsController;

	public TrackColorController(@NonNull OsmandApplication app,
	                            @Nullable SelectedGpxFile selectedGpx,
	                            @NonNull TrackDrawInfo drawInfo) {
		super(app);
		this.selectedGpx = selectedGpx;
		this.drawInfo = drawInfo;
		this.selectedState = findCardState(drawInfo.getColoringStyle());
	}

	@Override
	public void onBindCardContent(@NonNull FragmentActivity activity, @NonNull ViewGroup container,
	                              boolean nightMode, boolean usedOnMap) {
		container.removeAllViews();
		ColoringStyle coloringStyle = requireSelectedColoringStyle();
		ColoringType coloringType = coloringStyle.getType();

		if (!isAvailableInSubscription(coloringStyle)) {
			container.addView(new PromoBannerCard(activity).build());
		} else if (coloringType.isTrackSolid()) {
			View paletteView = new ColorsPaletteCard(activity, getColorsPaletteController()).build();
			if (drawInfo.getDrawnLineStyleType() != GpxLineStyleType.SOLID) {
				View descriptionView = new DescriptionCard(activity, R.string.gpx_color_desc_unavailable_for_style).build();
				container.addView(AndroidUiHelper.wrapWithLinearLayout(activity, LinearLayout.VERTICAL, paletteView, descriptionView));
			} else {
				container.addView(paletteView);
			}
		} else if (ColoringType.Companion.isColorTypeInPurpose(coloringType, ColoringPurpose.TRACK)
				&& coloringType.toGradientScaleType() != null) {
			GradientScaleType gradientScaleType = coloringType.toGradientScaleType();
			container.addView(new GradientColorsPaletteCard(activity, getGradientPaletteController(gradientScaleType)).build());
		} else {
			container.addView(new ColoringStyleDetailsCard(activity, getColoringStyleDetailsController()).build());
		}
	}

	@NonNull
	public SolidPaletteController getColorsPaletteController() {
		if (colorsPaletteController == null) {
			colorsPaletteController = new SolidPaletteController(app, drawInfo.getColor());
		}
		colorsPaletteController.setPaletteListener(getExternalListener());
		return colorsPaletteController;
	}

	@NonNull
	public GradientPaletteController getGradientPaletteController(@NonNull GradientScaleType gradientScaleType) {
		GradientPaletteCategory paletteCategory = gradientScaleType.toPaletteCategory();
		if (gradientPaletteController == null) {
			gradientPaletteController = new GradientPaletteController(
					app, paletteCategory, selectedGpx.getTrackSummaryAnalysis(app));
		}
		ColoringStyle coloringStyle = requireSelectedColoringStyle();
		String pointTag = coloringStyle.getType().isPointValue()
				? ColoringType.Companion.getPointValueTag(coloringStyle.getRouteInfoAttribute()) : null;
		gradientPaletteController.updatePalette(paletteCategory, drawInfo.getGradientColorName(), pointTag);
		gradientPaletteController.setPaletteListener(getExternalListener());
		return gradientPaletteController;
	}

	@Nullable
	public GradientPaletteController getGradientPaletteController() {
		return gradientPaletteController;
	}

	@NonNull
	private IColoringStyleDetailsController getColoringStyleDetailsController() {
		if (coloringStyleDetailsController == null) {
			GpxTrackAnalysis analysis = selectedGpx != null ? selectedGpx.getTrackSummaryAnalysis(app) : null;
			ColoringStyle selectedColoringStyle = drawInfo.getColoringStyle();
			coloringStyleDetailsController = new ColoringStyleDetailsCardController(app, selectedColoringStyle, analysis);
		}
		return coloringStyleDetailsController;
	}

	@Override
	public void askSelectColoringStyle(@NonNull ColoringStyle coloringStyle) {
		if (isDataAvailable(coloringStyle)) {
			super.askSelectColoringStyle(coloringStyle);
		} else {
			showUnavailableColoringStyleSnackBar(card.getActivity(), coloringStyle, card.getSelectorView());
		}
	}

	@Override
	protected void onColoringStyleSelected(@Nullable ColoringStyle coloringStyle) {
		super.onColoringStyleSelected(coloringStyle);
		if (coloringStyle != null) {
			IColoringStyleDetailsController styleDetailsController = getColoringStyleDetailsController();
			styleDetailsController.setColoringStyle(coloringStyle);
		}
	}

	public void onDestroy(@Nullable FragmentActivity activity) {
		if (activity != null && !activity.isChangingConfigurations()) {
			DialogManager manager = app.getDialogManager();
			manager.unregister(PROCESS_ID);
		}
	}

	@Override
	public int getSelectedControlsColor() {
		ColoringStyle style = requireSelectedColoringStyle();
		Integer color = style.getType() == TRACK_SOLID ? drawInfo.getColor() : null;
		return color != null ? color : GpxAppearanceAdapter.getTrackColor(app);
	}

	@Override
	protected boolean isCardStateAvailable(@NonNull CardState cardState) {
		return isDataAvailable((ColoringStyle) cardState.getTag());
	}

	protected boolean isDataAvailable(@Nullable ColoringStyle coloringStyle) {
		if (coloringStyle == null) {
			return false;
		}
		if (!coloringStyle.getType().isTrackSolid() && drawInfo.getDrawnLineStyleType() != GpxLineStyleType.SOLID) {
			return false;
		}
		if (selectedGpx == null || coloringStyle.getType() != ATTRIBUTE && drawInfo.isCurrentRecording()) {
			return true;
		}
		return isAvailableForDrawingTrack(app, coloringStyle, selectedGpx);
	}

	private void showUnavailableColoringStyleSnackBar(@NonNull FragmentActivity activity,
	                                                  @NonNull ColoringStyle coloringStyle,
	                                                  @NonNull View view) {
		ColoringType coloringType = coloringStyle.getType();
		String text = "";
		if (!coloringType.isTrackSolid() && drawInfo.getDrawnLineStyleType() != GpxLineStyleType.SOLID) {
			text = app.getString(R.string.gpx_color_unavailable_for_line_style);
		} else if (coloringType == ColoringType.SPEED) {
			text = app.getString(R.string.track_has_no_speed);
		} else if (CollectionUtils.equalsToAny(coloringType, ColoringType.ALTITUDE, ColoringType.SLOPE)) {
			text = app.getString(R.string.track_has_no_altitude);
		} else if (coloringType.isRouteInfoAttribute()) {
			text = app.getString(R.string.track_has_no_needed_data);
		}
		text += " " + app.getString(R.string.select_another_colorization);
		Snackbar snackbar = Snackbar.make(view, text, Snackbar.LENGTH_LONG)
				.setAnchorView(activity.findViewById(R.id.dismiss_button));
		UiUtilities.setupSnackbar(snackbar, card.isNightMode());
		snackbar.show();
	}

	@Override
	@NonNull
	protected ColoringType[] getSupportedColoringTypes() {
		return ColoringType.Companion.valuesOf(ColoringPurpose.TRACK);
	}

	/** Adds every value recorded with the points of this track (sensors, OBD, values found in the file), before road attributes. */
	@NonNull
	@Override
	protected List<ColoringStyle> getSupportedColoringStyles() {
		List<ColoringStyle> styles = super.getSupportedColoringStyles();
		// only the full analysis knows which values the points carry
		GpxTrackAnalysis analysis = selectedGpx != null ? selectedGpx.getFullTrackAnalysis(app) : null;
		if (analysis == null) {
			return styles;
		}
		int index = 0;
		while (index < styles.size() && !styles.get(index).getType().isRouteInfoAttribute()) {
			index++;
		}
		for (String tag : GPXDataSetType.getPointValueTags(analysis)) {
			styles.add(index++, new ColoringStyle(ColoringType.POINT_VALUE, ColoringType.Companion.getPointValueName(tag)));
		}
		return styles;
	}
	public static void saveCustomColorsToTracks(@NonNull OsmandApplication app, int prevColor, int newColor) {
		GpxDbHelper gpxDbHelper = app.getGpxDbHelper();
		List<GpxDataItem> gpxDataItems = gpxDbHelper.getItems();
		for (GpxDataItem dataItem : gpxDataItems) {
			Integer color = dataItem.getParameter(COLOR);
			if (Algorithms.objectEquals(prevColor, color)) {
				gpxDbHelper.updateDataItemParameter(dataItem, COLOR, newColor);
			}
		}
		List<SelectedGpxFile> files = app.getSelectedGpxHelper().getSelectedGPXFiles();
		for (SelectedGpxFile selectedGpxFile : files) {
			if (prevColor == selectedGpxFile.getGpxFile().getColor(0)) {
				selectedGpxFile.getGpxFile().setColor(newColor);
			}
		}
	}

	@NonNull
	public static TrackColorController getInstance(
			@NonNull OsmandApplication app, @Nullable SelectedGpxFile selectedGpx,
			@NonNull TrackDrawInfo drawInfo, @NonNull IColorCardControllerListener listener
	) {
		DialogManager dialogManager = app.getDialogManager();
		TrackColorController controller = (TrackColorController) dialogManager.findController(PROCESS_ID);
		if (controller == null) {
			controller = new TrackColorController(app, selectedGpx, drawInfo);
			dialogManager.register(PROCESS_ID, controller);
		}
		controller.setListener(listener);
		return controller;
	}
}
