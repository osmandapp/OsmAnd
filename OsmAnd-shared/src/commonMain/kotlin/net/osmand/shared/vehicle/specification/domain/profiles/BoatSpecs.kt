package net.osmand.shared.vehicle.specification.domain.profiles

import net.osmand.shared.units.LengthUnits
import net.osmand.shared.vehicle.specification.domain.Specification
import net.osmand.shared.vehicle.specification.domain.SpecificationType
import net.osmand.shared.vehicle.specification.domain.util.Assets
import net.osmand.shared.vehicle.specification.domain.util.UnitValues

class BoatSpecs : VehicleSpecs(
    mapOf(
        SpecificationType.WIDTH to Specification(
            assets = Assets(
                iconDayName = "img_help_vessel_width_day",
                iconNightName = "img_help_vessel_width_night",
                summaryName = "vessel_width_limit_description"
            ),
            metric = UnitValues(
                units = LengthUnits.METERS,
                values = listOf(1.5f, 2.0f, 3.0f, 4.0f, 5.0f, 6.0f, 7.0f, 8.0f, 9.0f, 10.0f, 11.0f, 12.0f, 13.0f, 14.0f, 15.0f)
            ),
            imperial = UnitValues(
                units = LengthUnits.FEET,
                values = listOf(5f, 6.5f, 10f, 13f, 16f, 19.5f, 23f, 26f, 29f, 33f, 35f, 39f, 42f, 46f, 49f)
            )
        ),

        SpecificationType.HEIGHT to Specification(
            assets = Assets(
                iconDayName = "img_help_vessel_height_day",
                iconNightName = "img_help_vessel_height_night",
                summaryName = "vessel_height_limit_description"
            ),
            metric = UnitValues(
                units = LengthUnits.METERS,
                values = listOf(1.5f, 2.0f, 4.0f, 6.0f, 8.0f, 10.0f, 12.0f, 14.0f, 16.0f, 18.0f, 20.0f, 22.0f, 24.0f, 26.0f, 28.0f, 30.0f)
            ),
            imperial = UnitValues(
                units = LengthUnits.FEET,
                values = listOf(5f, 6.5f, 13f, 19f, 26f, 33f, 40f, 46f, 52f, 59f, 65f, 72f, 79f, 85f, 92f, 98f)
            )
        ),

        SpecificationType.LENGTH to Specification(
            assets = Assets(
                iconDayName = "img_help_vessel_length_day",
                iconNightName = "img_help_vessel_length_night",
                summaryName = "vessel_length_limit_description"
            ),
            metric = UnitValues(
                units = LengthUnits.METERS,
                values = listOf(3f, 4f, 5f, 6f, 7f, 8f, 9f, 9.5f, 10f, 12f, 15f, 18f, 20f, 22f, 25f, 30f, 38.5f, 40f, 50f, 60f, 80f, 110f, 135f, 190f)
            ),
            imperial = UnitValues(
                units = LengthUnits.FEET,
                values = listOf(10f, 13f, 16f, 20f, 23f, 26f, 30f, 31f, 33f, 39f, 49f, 59f, 66f, 72f, 82f, 98f, 126f, 131f, 164f, 197f, 262f, 361f, 443f, 623f)
            )
        )
    )
)