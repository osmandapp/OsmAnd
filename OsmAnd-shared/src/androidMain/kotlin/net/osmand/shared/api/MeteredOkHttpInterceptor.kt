package net.osmand.shared.api

import net.osmand.shared.util.PlatformUtil
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer

/**
 * OkHttp network interceptor: blocks a switched-off [DataUsageGroup] and counts the bytes that
 * really go over the network (cache hits never reach a network interceptor).
 */
class MeteredOkHttpInterceptor(private val group: DataUsageGroup? = null) : Interceptor {

	override fun intercept(chain: Interceptor.Chain): Response {
		val request = chain.request()
		val meter = PlatformUtil.getNetworkAPI().trafficMeter ?: return chain.proceed(request)
		val group = group ?: DataUsageGroup.ofUrl(request.url.toString())
		if (!meter.isAllowed(group)) {
			throw DataUsageBlockedException(group)
		}
		val sent = request.body?.contentLength()?.coerceAtLeast(0) ?: 0
		if (sent > 0) {
			meter.onTraffic(group, 0, sent)
		}
		val response = chain.proceed(request)
		val body = response.body ?: return response
		return response.newBuilder().body(CountingBody(body, group, meter)).build()
	}

	private class CountingBody(
		private val delegate: ResponseBody,
		private val group: DataUsageGroup,
		private val meter: NetworkTrafficMeter
	) : ResponseBody() {

		private val source = object : ForwardingSource(delegate.source()) {
			override fun read(sink: Buffer, byteCount: Long): Long {
				val read = super.read(sink, byteCount)
				if (read > 0) {
					meter.onTraffic(group, read, 0)
				}
				return read
			}
		}.buffer()

		override fun contentType() = delegate.contentType()

		override fun contentLength() = delegate.contentLength()

		override fun source() = source

		override fun close() = delegate.close()
	}
}
