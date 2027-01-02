package net.osmand.shared.power

enum class PowerZone(val number: Int, private val maxFtpShare: Double) {
	RECOVERY(1, 0.55),
	ENDURANCE(2, 0.75),
	TEMPO(3, 0.90),
	THRESHOLD(4, 1.05),
	VO2_MAX(5, 1.20),
	ANAEROBIC(6, 1.50),
	SPRINT(7, Double.MAX_VALUE);

	companion object {
		fun of(watts: Double, ftp: Int): PowerZone = entries.first { watts / ftp <= it.maxFtpShare }
	}
}
