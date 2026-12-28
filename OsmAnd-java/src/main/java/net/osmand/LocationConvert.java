package net.osmand;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.StringTokenizer;

public class LocationConvert {

	////////////////////////////////////////////////////////////////////////////
	// THIS code is copied from Location.convert() in order to change locale
	// and to fix bug in android implementation : doesn't convert if min = 59.23 or sec = 59.32 or deg=179.3
 	public static final int FORMAT_DEGREES = 0;
	public static final int FORMAT_MINUTES = 1;
	public static final int FORMAT_SECONDS = 2;
	public static final int UTM_FORMAT = 3;
	public static final int OLC_FORMAT = 4;
	public static final int MGRS_FORMAT = 5;
	public static final int SWISS_GRID_FORMAT = 6;
	public static final int SWISS_GRID_PLUS_FORMAT = 7;
	public static final int MAIDENHEAD_FORMAT = 8;
	private static final char DELIM = ':';
	private static final char DELIMITER_DEGREES = '°';
	private static final char DELIMITER_MINUTES = '′';
	private static final char DELIMITER_SECONDS = '″';
	private static final char DELIMITER_SPACE = ' ';
	// DecimalFormat is costly to create and not thread safe: one cache per thread, as in OsmAndFormatter
	private static final ThreadLocal<Map<String, DecimalFormat>> DECIMAL_FORMATS = new ThreadLocal<>();

	

	/**
     * Converts a String in one of the formats described by
     * FORMAT_DEGREES, FORMAT_MINUTES, or FORMAT_SECONDS into a
     * double.
     *
     * @throws NullPointerException if coordinate is null
     * @throws IllegalArgumentException if the coordinate is not
     * in one of the valid formats.
     */
    public static double convert(String coordinate, boolean throwException) {
    	coordinate = coordinate.replace(' ', ':').replace('#', ':').replace(',', '.')
    			.replace('\'', ':').replace('\"', ':');
        if (coordinate == null) {
        	if(!throwException) {
        		return Double.NaN;
        	} else {
        		throw new NullPointerException("coordinate");
        	}
        }

        boolean negative = false;
        if (coordinate.charAt(0) == '-') {
            coordinate = coordinate.substring(1);
            negative = true;
        }

        StringTokenizer st = new StringTokenizer(coordinate, ":");
        int tokens = st.countTokens();
        if (tokens < 1) {
        	if(!throwException) {
        		return Double.NaN;
        	} else {
        		throw new IllegalArgumentException("coordinate=" + coordinate);
        	}
        }
        try {
            String degrees = st.nextToken();
            double val;
            if (tokens == 1) {
                val = Double.parseDouble(degrees);
                return negative ? -val : val;
            }

            String minutes = st.nextToken();
            int deg = Integer.parseInt(degrees);
            double min;
            double sec = 0.0;

            if (st.hasMoreTokens()) {
                min = Integer.parseInt(minutes);
                String seconds = st.nextToken();
                sec = Double.parseDouble(seconds);
            } else {
                min = Double.parseDouble(minutes);
            }

            boolean isNegative180 = negative && (deg == 180) &&
                (min == 0) && (sec == 0);

            // deg must be in [0, 179] except for the case of -180 degrees
            if ((deg < 0.0) || (deg > 180 && !isNegative180)) {
            	if(!throwException) {
            		return Double.NaN;
            	} else {
            		throw new IllegalArgumentException("coordinate=" + coordinate);
            	}
            }
            if (min < 0 || min > 60d) {
            	if(!throwException) {
            		return Double.NaN;
            	} else {
            		throw new IllegalArgumentException("coordinate=" +
                        coordinate);
            	}
            }
            if (sec < 0 || sec > 60d) {
            	if(!throwException) {
            		return Double.NaN;
            	} else {
            		throw new IllegalArgumentException("coordinate=" +
                        coordinate);
            	}
            }

            val = deg*3600.0 + min*60.0 + sec;
            val /= 3600.0;
            return negative ? -val : val;
        } catch (NumberFormatException nfe) {
        	if(!throwException) {
        		return Double.NaN;
        	} else {
        		throw new IllegalArgumentException("coordinate=" + coordinate);
        	}
        }
    }


	public static String convert(double coordinate, int outputType) {
		if (coordinate < -180.0 || coordinate > 180.0 || Double.isNaN(coordinate)) {
			throw new IllegalArgumentException("coordinate=" + coordinate); //$NON-NLS-1$
		}
		if ((outputType != FORMAT_DEGREES) && (outputType != FORMAT_MINUTES) && (outputType != FORMAT_SECONDS)) {
			throw new IllegalArgumentException("outputType=" + outputType); //$NON-NLS-1$
		}

		StringBuilder sb = new StringBuilder();

		// Handle negative values
		if (coordinate < 0) {
			sb.append('-');
			coordinate = -coordinate;
		}

		DecimalFormat df = getDecimalFormat("##0.00000"); //$NON-NLS-1$
		if (outputType == FORMAT_MINUTES || outputType == FORMAT_SECONDS) {
			// Round once to the printed 0.00001 so the last field carries instead of showing 60
			long fieldsPerDegree = outputType == FORMAT_SECONDS ? 3600 : 60;
			long units = Math.round(coordinate * fieldsPerDegree * 100000);
			sb.append(units / (fieldsPerDegree * 100000)).append(DELIM);
			if (outputType == FORMAT_SECONDS) {
				sb.append(units / (60 * 100000) % 60).append(DELIM);
			}
			coordinate = units % (60 * 100000) / 100000.0;
		}
		sb.append(df.format(coordinate));
		return sb.toString();
	}

	public static String convertLatitude(double latitude, int outputType, boolean addCardinalDirection) throws IllegalArgumentException {
		if (latitude < -90.0 || latitude > 90.0 || Double.isNaN(latitude)) {
			throw new IllegalArgumentException("latitude=" + latitude);
		}
		if ((outputType != FORMAT_DEGREES) && (outputType != FORMAT_MINUTES) && (outputType != FORMAT_SECONDS)) {
			throw new IllegalArgumentException("outputType=" + outputType);
		}

		StringBuilder sb = new StringBuilder();

		// Handle negative values and append cardinal directions if necessary
		if (!addCardinalDirection && latitude < 0) {
			sb.append('-');
		}
		formatDegrees(latitude < 0 ? -latitude : latitude, outputType, sb);
		if (addCardinalDirection) {
			sb.append(' ').append(latitude < 0 ? 'S' : 'N');
		}
		return sb.toString();
	}

	public static String convertLongitude(double longitude, int outputType, boolean addCardinalDirection) {
		if (longitude < -180.0 || longitude > 180.0 || Double.isNaN(longitude)) {
			throw new IllegalArgumentException("longitude=" + longitude);
		}
		if ((outputType != FORMAT_DEGREES) && (outputType != FORMAT_MINUTES) && (outputType != FORMAT_SECONDS)) {
			throw new IllegalArgumentException("outputType=" + outputType);
		}

		StringBuilder sb = new StringBuilder();

		// Handle negative values and append cardinal directions if necessary
		if (!addCardinalDirection && longitude < 0) {
			sb.append('-');
		}
		formatDegrees(longitude < 0 ? -longitude : longitude, outputType, sb);
		if (addCardinalDirection) {
			sb.append(' ').append(longitude < 0 ? 'W' : 'E');
		}
		return sb.toString();
	}

	private static String formatDegrees(double coordinate, int outputType, StringBuilder sb) {
		if (outputType == FORMAT_DEGREES) {
			sb.append(getDecimalFormat("##0.00000").format(coordinate));
			sb.append(DELIMITER_DEGREES);
		} else if (outputType == FORMAT_MINUTES) {
			// Round once to the printed 0.001' so the minutes carry instead of showing 60.000'
			long thousandths = Math.round(coordinate * 60000);
			sb.append(thousandths / 60000).append(DELIMITER_DEGREES).append(DELIMITER_SPACE);
			sb.append(getDecimalFormat("00.000").format(thousandths % 60000 / 1000.0));
			sb.append(DELIMITER_MINUTES);
		} else if (outputType == FORMAT_SECONDS) {
			long tenths = Math.round(coordinate * 36000);
			sb.append(tenths / 36000).append(DELIMITER_DEGREES).append(DELIMITER_SPACE);
			sb.append(tenths / 600 % 60).append(DELIMITER_MINUTES).append(DELIMITER_SPACE);
			sb.append(getDecimalFormat("00.0").format(tenths % 600 / 10.0));
			sb.append(DELIMITER_SECONDS);
		}
		return sb.toString();
	}

	private static DecimalFormat getDecimalFormat(String pattern) {
		Map<String, DecimalFormat> formats = DECIMAL_FORMATS.get();
		if (formats == null) {
			formats = new HashMap<>();
			DECIMAL_FORMATS.set(formats);
		}
		return formats.computeIfAbsent(pattern, p -> new DecimalFormat(p, new DecimalFormatSymbols(Locale.US)));
	}
}