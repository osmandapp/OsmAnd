package net.osmand.plus.plugins.development;

import android.app.ActionBar;
import android.content.DialogInterface;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.LinearLayout.LayoutParams;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.ColorUtils;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.R;
import net.osmand.plus.activities.OsmandActionBarActivity;
import net.osmand.plus.routing.data.StreetName;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.InsetTarget;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.plus.voice.CommandBuilder;
import net.osmand.plus.voice.CommandPlayer;
import net.osmand.plus.voice.JsTtsCommandPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;


/**
 * Test Voice activity
 */
public class TestVoiceActivity extends OsmandActionBarActivity {

	private String osmandVoice ="";
	private String osmandVoiceLang ="";
	private Button buttonInfo;
	private Button buttonDelay;
	private Button buttonDisplay;

	@Override
	public void onCreate(Bundle icicle) {
		app.applyTheme(this);
		super.onCreate(icicle);

		getWindow().setUiOptions(ActivityInfo.UIOPTION_SPLIT_ACTION_BAR_WHEN_NARROW);
		getSupportActionBar().setNavigationMode(ActionBar.NAVIGATION_MODE_STANDARD);

		LinearLayout gl = new LinearLayout(this);
		gl.setId(R.id.root);
		gl.setOrientation(LinearLayout.VERTICAL);

		int contentPadding = AndroidUtils.dpToPx(this, 16);

		TextView tv = new TextView(this);
		tv.setText(R.string.test_voice_desrc);
		tv.setPadding(contentPadding, AndroidUtils.dpToPx(this, 12), contentPadding, AndroidUtils.dpToPx(this, 8));
		gl.addView(tv, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

		ScrollView sv = new ScrollView(this);
		sv.setId(R.id.scroll_view);
		sv.setClipToPadding(false);
		gl.addView(sv, new LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
				android.view.ViewGroup.LayoutParams.MATCH_PARENT));
		LinearLayout ll = new LinearLayout(this);
		ll.setId(R.id.container);
		ll.setOrientation(LinearLayout.VERTICAL);
		ll.setPadding(0, 0, 0, AndroidUtils.dpToPx(this, 16));
		sv.addView(ll, new LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
				android.view.ViewGroup.LayoutParams.MATCH_PARENT));

		// add buttons
		setContentView(gl);
		getSupportActionBar().setTitle(R.string.test_voice_prompts);
		getSupportActionBar().setElevation(0);

		selectVoice(ll);
	}

	@Override
	public InsetTargetsCollection getInsetTargets() {
		InsetTargetsCollection collection = new InsetTargetsCollection();
		collection.replace(InsetTarget.createScrollable(R.id.scroll_view));
		collection.add(InsetTarget.createRootInset().build());
		return collection;
	}

	private void selectVoice(LinearLayout ll) {
		String[] entries;
		String[] entrieValues;
		Set<String> voiceFiles = app.getRoutingOptionsHelper().getVoiceFiles(this);
		entries = new String[voiceFiles.size() ];
		entrieValues = new String[voiceFiles.size() ];
		int k = 0;
		int selected = 0;
		for (String s : voiceFiles) {
			entries[k] = s;
			entrieValues[k] = s;
			if(s.equals(settings.VOICE_PROVIDER.get())) {
				selected = k;
			}
			k++;
		}
		AlertDialog.Builder bld = new AlertDialog.Builder(this);
		bld.setSingleChoiceItems(entrieValues, selected, (dialog, which) -> {
			getSupportActionBar().setTitle(app.getString(R.string.test_voice_prompts) + " (" + entrieValues[which] + ")");
			settings.VOICE_PROVIDER.set(entrieValues[which]);
			app.initVoiceCommandPlayer(TestVoiceActivity.this,
					settings.APPLICATION_MODE.get(), () -> {
						CommandPlayer commandPlayer = app.getRoutingHelper().getVoiceRouter().getPlayer();
						if (commandPlayer == null) {
							app.showShortToastMessage("Voice player not initialized");
						} else {
							osmandVoice = entrieValues[which];
							osmandVoiceLang = commandPlayer.getLanguage();
							addButtons(ll, commandPlayer);
						}
					}, true, true, true, false);
			dialog.dismiss();
		});
		bld.show();
	}

	private String getVoiceSystemInfo() {
		String v ="";
		v += " \u25CF App routing profile: " + app.getRoutingHelper().getAppMode().getStringKey();

		int stream = settings.AUDIO_MANAGER_STREAM.getModeValue(app.getRoutingHelper().getAppMode());
		if (stream == 3) {
			v += "\n \u25CF Voice guidance output: Media/music audio";
		} else if (stream == 5) {
			v += "\n \u25CF Voice guidance output: Notification audio";
		} else if (stream == 0) {
			v += "\n \u25CF Voice guidance output: Phone call audio";
		} else {
			v += "\n \u25CF Voice guidance output: " + stream;
		}

		v += "\n \u25CF OsmAnd voice: " + osmandVoice;
		v += "\n \u25CF OsmAnd voice language: " + osmandVoiceLang;

		v += "\n \u25CF TTS voice language availability: " + JsTtsCommandPlayer.getTtsVoiceStatus();
		v += "\n \u25CF TTS voice actually used: " + JsTtsCommandPlayer.getTtsVoiceUsed();

		if (stream == 0) {
			v += "\n \u25CF BT SCO: " + CommandPlayer.getBluetoothScoStatus();
		} else {
			v += "\n \u25CF BT SCO: The current app profile is not set to use 'Phone call audio'.";
		}

		//OsmandPreference<Integer> pref = settings.VOICE_PROMPT_DELAY[stream];
		//if(pref != null) {
		//	v += "\n \u25CF Voice prompt delay for selected output: " + pref.get() + "\u00A0ms";
		//}
		return v;
	}

	private void addButtons(LinearLayout ll, CommandPlayer p) {
		addButton(ll, "Route calculated and number tests:", builder(p));
		addButton(ll, "\u25BA (1.1)  New route calculated, 150m, 230sec (00:03:50)", builder(p).newRouteCalculated(150, 230));
		addButton(ll, "\u25BA (1.2)  New route calculated, 1350m, 3680sec (01:01:20)", builder(p).newRouteCalculated(1350, 3680));
		addButton(ll, "\u25BA (1.3)  New route calculated 3700m, 7320sec (02:02)", builder(p).newRouteCalculated(3700, 7320));
		addButton(ll, "\u25BA (1.4)  New route calculated 9100m, 10980sec (03:03)", builder(p).newRouteCalculated(9100, 10980));
		addButton(ll, "\u25BA (1.5)  New route calculated, 1500m, 4820sec (01:20:20)", builder(p).newRouteCalculated(1500, 4820));
		addButton(ll, "\u25BA (2.1)  Route recalculated 11500m, 18600sec (05:10)", builder(p).routeRecalculated(11500, 18600));
		addButton(ll, "\u25BA (2.2)  Route recalculated 19633m, 26700sec (07:25)", builder(p).routeRecalculated(19633, 26700) );
		addButton(ll, "\u25BA (2.3)  Route recalculated 89750m, 55800sec (15:30)", builder(p).routeRecalculated(89750, 55800) );
		addButton(ll, "\u25BA (2.4)  Route recalculated 125900m, 92700sec (25:45)", builder(p).routeRecalculated(125900, 92700) );

		addButton(ll, "All turn types: prepareTurn, makeTurnIn, turn, takeExit, takeExitIn:", builder(p));
		addButton(ll, "\u25BA (3.1)  After 1520m turn slightly left", builder(p).prepareTurn(CommandPlayer.A_LEFT_SL, 1520, street(p, "")));
		addButton(ll, "\u25BA (3.2)  In 450m turn sharply left onto 'Hauptstra"+"\u00df"+"e', then bear right", builder(p).turn(CommandPlayer.A_LEFT_SH, 450, street(p, "Hauptstraße")).then().bearRight(street(p, "")));
		addButton(ll, "\u25BA (3.3)  Turn left, then in 100m turn slightly right", builder(p).turn(CommandPlayer.A_LEFT, street(p, "")).then().turn(CommandPlayer.A_RIGHT_SL, 100, street(p, "")));
		addButton(ll, "\u25BA (3.4)  After 3100m turn right onto 'SR 80' toward 'Rome'", builder(p).prepareTurn(CommandPlayer.A_RIGHT, 3100, street(p,  "SR 80", "", "Rome")));
		addButton(ll, "\u25BA (3.5)  In 370m turn slightly right onto 'Route 23' 'Main Street', then bear left", builder(p).turn(CommandPlayer.A_RIGHT_SL, 370, street(p, "Route 23", "Main Street", "")).then().bearLeft(street(p, "")));
		addButton(ll, "\u25BA (3.6)  Turn sharply right onto 'Dr.-Quinn-Stra"+"\u00df"+"e'", builder(p).turn(CommandPlayer.A_RIGHT_SH, street(p, "", "Dr.-Quinn-Straße", "")));
		addButton(ll, "\u25BA (3.7)  Turn slightly right onto exit 6 onto 'Amsterdam-Osdorp'", builder(p).takeExit(CommandPlayer.A_RIGHT_SL, "6", 6, street(p, "", "Amsterdam-Osdorp", "")));
		addButton(ll, "\u25BA (3.8)  In 350m turn slightly right onto exit 6, 'Amsterdam-Osdorp'", builder(p).takeExit(CommandPlayer.A_RIGHT_SL, 350, "6", 6, street(p, "", "Amsterdam-Osdorp", "")));
		addButton(ll, "\u25BA (3.9)  In 350m turn slightly right onto exit 6, 'Amsterdam-Osdorp' towards Osdorp", builder(p).takeExit(CommandPlayer.A_RIGHT_SL, 350, "6", 6, street(p, "", "Amsterdam-Osdorp", "Osdorp")));
		addButton(ll, "\u25BA (3.10)  In 350m turn slightly right to exit 6 towards 'Osdorp'", builder(p).takeExit(CommandPlayer.A_RIGHT_SL, 350, "6", 6, street(p, "", "", "Osdorp")));
		addButton(ll, "\u25BA (3.11)  Turn slightly right to exit 260B ", builder(p).takeExit(CommandPlayer.A_RIGHT_SL, "260 B", 260, street(p, "", "", "")));
		addButton(ll, "\u25BA (3.12)  Turn slightly left to exit 15B ", builder(p).takeExit(CommandPlayer.A_LEFT_SL, "15 B", 15, street(p, "", "", "")));

		addButton(ll, "Keep left/right: prepareTurn, makeTurnIn, turn:", builder(p));
		addButton(ll, "\u25BA (4.1)  After 1810m keep left ' '", builder(p).prepareTurn(CommandPlayer.A_LEFT_KEEP, 1810, street(p, "")));
		addButton(ll, "\u25BA (4.2)  In 400m keep left ' ' then in 80m keep right onto 'A1'", builder(p).turn(CommandPlayer.A_LEFT_KEEP, 400, street(p, "")).then().turn(CommandPlayer.A_RIGHT_KEEP, 80, street(p,"", "A1")));
		addButton(ll, "\u25BA (4.3)  Keep right on 'Highway 60'", builder(p).turn(CommandPlayer.A_RIGHT_KEEP, street(p, "Highway 60", "", "", "Highway 60")));
		addButton(ll, "\u25BA (4.4)  Turn left onto 'Broadway', then in 100m keep right and arrive at your destination 'Town Hall'",  
				builder(p).turn(CommandPlayer.A_LEFT, street(p, "Broadway"))
				.then().turn(CommandPlayer.A_RIGHT_KEEP, 100, street(p, "")).andArriveAtDestination("Town Hall"));
		addButton(ll, "Roundabouts: prepareTurn, makeTurnIn, turn:", builder(p));
		addButton(ll, "\u25BA (5.1)  After 1250m enter a roundabout", builder(p).prepareRoundAbout(1250, 3, street(p,"", "I 15", "Los Angeles")));
		addButton(ll, "\u25BA (5.2)  In 450m enter the roundabout and take the 1st exit onto 'I 15' toward 'Los Angeles'", builder(p).roundAbout(450, 0, 1, street(p,"", "I 15", "Los Angeles")));
		addButton(ll, "\u25BA (5.3)  Roundabout: Take the 2nd exit onto 'Highway 60'", builder(p).roundAbout(0, 2, street(p, "Highway 60")));

		addButton(ll, "U-turns: prepareTurn, makeTurnIn, turn, when possible:", builder(p));
		addButton(ll, "\u25BA (6.1)  After 640m make a U-turn", builder(p).prepareMakeUT(640, street(p, "")));
		addButton(ll, "\u25BA (6.2)  In 400m make a U-turn", builder(p).makeUT(400, street(p, "")));
		addButton(ll, "\u25BA (6.3)  Make a U-turn on 'Riviera'", builder(p).makeUT(street(p, "Riviera", "", "", "Riviera")));
		addButton(ll, "\u25BA (6.4)  When possible, make a U-turn", builder(p).makeUTwp());

		addButton(ll, "Go straight, follow the road, approaching:", builder(p));
		addButton(ll, "\u25BA (7.1)  Straight ahead", builder(p).goAhead());
		addButton(ll, "\u25BA (7.2)  Continue for 2350m to ' '", builder(p).goAhead(2350, street(p)));
		addButton(ll, "\u25BA (7.3)  Continue for 360m to 'Broadway' and arrive at your intermediate destination ' '", builder(p).goAhead(360, street(p,"Broadway")).andArriveAtIntermediatePoint(""));
		addButton(ll, "\u25BA (7.4)  Continue for 800m to 'Dr Martin Luther King Jr Boulevard' and arrive at your destination ' '", builder(p).goAhead(800, street(p,"", "Dr Martin Luther King Jr Boulevard")).andArriveAtDestination(""));
		addButton(ll, "\u25BA (7.5)  Continue for 200m and pass GPX waypoint 'Trailhead'", builder(p).goAhead(200, new StreetName()).andArriveAtWayPoint("Trailhead") );
		addButton(ll, "\u25BA (7.6)  Continue for 400m and pass favorite 'Brewery'", builder(p).goAhead(400, new StreetName()).andArriveAtFavorite("Brewery") );
		addButton(ll, "\u25BA (7.7)  Continue for 600m and pass POI 'Museum'", builder(p).goAhead(600, new StreetName()).andArriveAtPoi("Museum") );

		addButton(ll, "Arriving and passing points:", builder(p));
		addButton(ll, "\u25BA (8.1)  Arrive at your destination 'Home'", builder(p).arrivedAtDestination("Home"));
		addButton(ll, "\u25BA (8.2)  Arrive at your intermediate destination 'Friend'", builder(p).arrivedAtIntermediatePoint("Friend"));
		addButton(ll, "\u25BA (8.3)  Passing GPX waypoint 'Trailhead'", builder(p).arrivedAtWayPoint("Trailhead"));
		addButton(ll, "\u25BA (8.4)  Passing favorite 'Brewery'", builder(p).arrivedAtFavorite("Brewery"));
		addButton(ll, "\u25BA (8.5)  Passing POI 'Museum'", builder(p).arrivedAtPoi("Museum"));

		addButton(ll, "Attention prompts:", builder(p));
		addButton(ll, "\u25BA (9.1)  You are exceeding the speed limit '50' (18 m/s)", builder(p).speedAlarm(50, 18f));
		addButton(ll, "\u25BA (9.2)  Attention, speed camera", builder(p).attention("SPEED_CAMERA"));
		addButton(ll, "\u25BA (9.3)  Attention, border control", builder(p).attention("BORDER_CONTROL"));
		addButton(ll, "\u25BA (9.4)  Attention, railroad crossing", builder(p).attention("RAILWAY"));
		addButton(ll, "\u25BA (9.5)  Attention, traffic calming", builder(p).attention("TRAFFIC_CALMING"));
		addButton(ll, "\u25BA (9.6)  Attention, toll booth", builder(p).attention("TOLL_BOOTH"));
		addButton(ll, "\u25BA (9.7)  Attention, stop sign", builder(p).attention("STOP"));
		addButton(ll, "\u25BA (9.8)  Attention, pedestrian crosswalk", builder(p).attention("PEDESTRIAN"));
		addButton(ll, "\u25BA (9.9)  Attention, tunnel", builder(p).attention("TUNNEL"));
		addButton(ll, "\u25BA (9.10) Attention, tram crossing", builder(p).attention("TRAM"));

		addButton(ll, "Other prompts:", builder(p));
		addButton(ll, "\u25BA (10.1) GPS signal lost", builder(p).gpsLocationLost());
		addButton(ll, "\u25BA (10.2) GPS signal recovered", builder(p).gpsLocationRecover());
		addButton(ll, "\u25BA (10.3) You have been off the route for 1050m", builder(p).offRoute(1050));
		addButton(ll, "\u25BA (10.4) You are back on the route", builder(p).backOnRoute());

		addButton(ll, "System info and settings:", builder(p));
		addButton(ll, "\u25BA (11.1) (TAP TO FULLY POPULATE)\n" + getVoiceSystemInfo(), builder(p).attention(""));
		addButton(ll, "\u25BA (11.2) (TAP TO CHANGE)\n \u25CF Voice prompt delay for selected output: " +
				settings.VOICE_PROMPT_DELAY
				[settings.AUDIO_MANAGER_STREAM.getModeValue(app.getRoutingHelper().getAppMode())].get() +
				"\u00A0ms\n (Avoids car stereo cutting off prompts. Default is 1500\u00A0ms for Phone call audio, or else 0\u00A0ms.)", builder(p).attention(""));
		addButton(ll, "\u25BA (11.3) (TAP TO TOGGLE)\n \u25CF Display each TTS utterance on screen: " +
				settings.DISPLAY_TTS_UTTERANCE.get().toString(), builder(p).attention(""));

		addButton(ll, "Street names in the local voice (needs the TTS voice of that language):", builder(p));
		String[][] names = {{"de", "Bahnhofstraße"}, {"fr", "Avenue Jean Jaurès"}, {"it", "Corso della Libertà"}, {"es", "Calle de Alcalá"},
				{"pl", "Świętojańska"}, {"nl", "Nieuwezijds Voorburgwal"}, {"uk", "вулиця Хрещатик"}, {"ja", "明治通り"}};
		for (int i = 0; i < names.length; i++) {
			String language = names[i][0];
			String name = names[i][1];
			addButton(ll, "\u25BA (12." + (i + 1) + "a)  In 200m turn right onto '" + name + "', then turn left: local voice (" + language + ")",
					builder(p).turn(CommandPlayer.A_RIGHT, 200, street(p, "", name).setVoiceLanguage(language)).then().turn(CommandPlayer.A_LEFT, street(p, "")));
			addButton(ll, "\u25BA (12." + (i + 1) + "b)  The same in one voice",
					builder(p).turn(CommandPlayer.A_RIGHT, 200, street(p, "", name)).then().turn(CommandPlayer.A_LEFT, street(p, "")));
		}
		ll.forceLayout();
	}

	private StreetName street(CommandPlayer p, String... args) {
		Map<String, String> res = new HashMap<>();
		if (!p.supportsStructuredStreetNames()) {
			return new StreetName();
		}
		String[] streetNames = {"toRef", "toStreetName", "toDest", "fromRef", "fromStreetName", "fromDest"};
		for (int i = 0; i < args.length; i++) {
			res.put(streetNames[i], args[i]);
		}
		for (String streetName : streetNames) {
			if (res.get(streetName) == null) {
				res.put(streetName, "");
			}
		}
		return new StreetName(res);
	}

	private CommandBuilder builder(CommandPlayer p){
		return p.newCommandBuilder();
	}

	public void addButton(ViewGroup layout, String description, CommandBuilder builder) {
		boolean isHeadline = !description.startsWith("\u25BA (");
		boolean nightMode = app.getDaynightHelper().isNightMode(settings.APPLICATION_MODE.get(), ThemeUsageContext.APP);
		// Text drawn in the app's active/accent color always contrasts with the plain
		// page background (it is the same color the app uses elsewhere for links and
		// active state text), so it is safe in both themes without per-theme math.
		int activeColor = ColorUtilities.getActiveColor(this, nightMode);

		Button button = new Button(this);
		button.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
		button.setAllCaps(false);
		button.setTransformationMethod(null); //or else button text is all upper case
		button.setText(description);
		button.setTextColor(activeColor);

		int hMargin = AndroidUtils.dpToPx(this, 16);
		LayoutParams params = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
		params.leftMargin = hMargin;
		params.rightMargin = hMargin;
		if (isHeadline) {
			// Section headlines: bold accent-colored label, no button chrome
			button.setBackground(null);
			button.setTypeface(button.getTypeface(), Typeface.BOLD);
			button.setPadding(0, AndroidUtils.dpToPx(this, 20), 0, AndroidUtils.dpToPx(this, 6));
			params.topMargin = AndroidUtils.dpToPx(this, 4);
		} else {
			button.setBackground(createOutlinedButtonBackground(activeColor));
			int vPad = AndroidUtils.dpToPx(this, 12);
			int hPad = AndroidUtils.dpToPx(this, 14);
			button.setPadding(hPad, vPad, hPad, vPad);
			params.topMargin = AndroidUtils.dpToPx(this, 4);
			params.bottomMargin = AndroidUtils.dpToPx(this, 4);
		}
		button.setLayoutParams(params);

		if (description.startsWith("\u25BA (11.1)")) {
			// Buttons with refreshable caption
			buttonInfo = button;
		} else if (description.startsWith("\u25BA (11.2)")) {
			buttonDelay = button;
		} else if (description.startsWith("\u25BA (11.3)")) {
			buttonDisplay = button;
		}

		layout.addView(button);
		button.setOnClickListener(new View.OnClickListener() {

			@Override
			public void onClick(View v) {
				builder.play();
				if (description.startsWith("\u25BA (11.1)")) {
					buttonInfo.setText("\u25BA (11.1) Voice system info:\n" + getVoiceSystemInfo());
					// app.showToastMessage("Info refreshed.");
				}
				if (description.startsWith("\u25BA (11.2)")) {
					int ams = settings.AUDIO_MANAGER_STREAM.getModeValue(app.getRoutingHelper().getAppMode());
					OsmandPreference<Integer> pref = settings.VOICE_PROMPT_DELAY[ams];
					if (pref != null) {
						if (pref.get() >= 3000) {
							pref.set(0);
						} else {
							pref.set(pref.get() + 500);
						}
						// app.showToastMessage("Voice prompt delay changed to " + pref.get() + "\u00A0ms.");
					}
					buttonDelay.setText("\u25BA (11.2) (TAP TO CHANGE)\n \u25CF Voice prompt delay for selected output: " +
							settings.VOICE_PROMPT_DELAY[ams].get() +
							"\u00A0ms\n (Avoids car stereo cutting off prompts. Default is 1500\u00A0ms for Phone call audio, or else 0\u00A0ms.)");
				}
				if (description.startsWith("\u25BA (11.3)")) {
					if (settings.DISPLAY_TTS_UTTERANCE.get() == false) {
						settings.DISPLAY_TTS_UTTERANCE.set(true);
					} else {
						settings.DISPLAY_TTS_UTTERANCE.set(false);
					}
					buttonDisplay.setText("\u25BA (11.3) (TAP TO TOGGLE)\n \u25CF Display each TTS utterance on screen: " +
							settings.DISPLAY_TTS_UTTERANCE.get().toString());
				}
			}
		});
	}

	@NonNull
	private Drawable createOutlinedButtonBackground(int color) {
		float radius = AndroidUtils.dpToPxF(this, 10);
		GradientDrawable shape = new GradientDrawable();
		shape.setShape(GradientDrawable.RECTANGLE);
		shape.setCornerRadius(radius);
		shape.setColor(android.graphics.Color.TRANSPARENT);
		shape.setStroke(AndroidUtils.dpToPx(this, 1), color);

		ColorStateList rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 40));
		return new RippleDrawable(rippleColor, shape, shape);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		int itemId = item.getItemId();
		switch (itemId) {
			case android.R.id.home:
				finish();
				return true;
		}
		return false;
	}

	@Override
	public String getAnalyticsScreen() {
		return "test_voice";
	}
}
