package net.osmand.plus.plugins.weather;

import android.os.SystemClock;

import androidx.annotation.NonNull;

import net.osmand.PlatformUtil;
import net.osmand.core.jni.IQueryController;
import net.osmand.core.jni.IWebClient.DataRequest;
import net.osmand.core.jni.SWIGTYPE_p_QByteArray;
import net.osmand.core.jni.SwigUtilities;
import net.osmand.core.jni.interface_IWebClient;
import net.osmand.plus.utils.AndroidNetworkUtils;
import net.osmand.plus.utils.AndroidNetworkUtils.NetworkProgress;

import org.apache.commons.logging.Log;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class WeatherWebClient extends interface_IWebClient {

	private final Log LOG = PlatformUtil.getLog(WeatherWebClient.class);

	// the core retries a failed download of a file it has no sooner (GEOTIFF_FRESHNESS_PERIOD)
	private static final long MISSING_FILE_RECHECK_PERIOD = 15 * 60 * 1000;

	private WeatherWebClientListener downloadStateListener;
	private final AtomicInteger activeRequestsCounter = new AtomicInteger(0);
	private final Map<String, Long> missingFiles = new ConcurrentHashMap<>();

	public enum DownloadState {
		IDLE,
		STARTED,
		FINISHED
	}

	public interface WeatherWebClientListener {
		void onDownloadStateChanged(@NonNull DownloadState downloadState, int activeRequestsCounter);
	}

	public WeatherWebClient() {
	}

	@Override
	public SWIGTYPE_p_QByteArray downloadData(String url, DataRequest dataRequest, String userAgent) {
		return SwigUtilities.emptyQByteArray();
	}

	@Override
	public String downloadString(String url, DataRequest dataRequest) {
		return "";
	}

	@Override
	public long downloadFile(String url, String fileName, long lastTime, DataRequest dataRequest) {
		long time = SystemClock.elapsedRealtime();
		Long missingTime = missingFiles.get(url);
		if (missingTime != null && time - missingTime < MISSING_FILE_RECHECK_PERIOD) {
			return -1;
		}
		IQueryController queryController = dataRequest.getQueryController();
		long result = AndroidNetworkUtils.downloadModifiedFile(url, new File(fileName), false, lastTime, new NetworkProgress() {
			@Override
			public boolean isInterrupted() {
				if (queryController != null) {
					return queryController.isAborted();
				}
				return false;
			}

			@Override
			public void startTask(String taskName, int work) {
				super.startTask(taskName, work);
				int requestsCount = activeRequestsCounter.incrementAndGet();
				notifyDownloadStateChanged(DownloadState.STARTED, requestsCount);
			}

			@Override
			public void finishTask() {
				super.finishTask();
				int requestsCount = activeRequestsCounter.decrementAndGet();
				notifyDownloadStateChanged(DownloadState.FINISHED, requestsCount);
			}
		});
		if (result == AndroidNetworkUtils.FILE_NOT_FOUND) {
			missingFiles.values().removeIf(missing -> time - missing >= MISSING_FILE_RECHECK_PERIOD);
			missingFiles.put(url, time);
			return -1;
		}
		return result;
	}

	int getActiveRequestsCount() {
		return activeRequestsCounter.get();
	}

	void setDownloadStateListener(@NonNull WeatherWebClientListener listener) {
		downloadStateListener = listener;
	}

	void cleanupResources() {
		downloadStateListener = null;
	}

	private void notifyDownloadStateChanged(@NonNull DownloadState downloadState, int requestsCount) {
		if (downloadStateListener != null) {
			downloadStateListener.onDownloadStateChanged(downloadState, requestsCount);
		}
	}
}
