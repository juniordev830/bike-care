private fun assertEquals(expected: Any?, actual: Any?, label: String = "") {
    check(expected == actual) { "$label expected=$expected actual=$actual" }
}

private fun fails(block: () -> Unit) {
    check(runCatching(block).isFailure) { "Expected failure" }
}

private fun <T> assertListCannotBeCleared(items: List<T>) {
    check(items.isNotEmpty())
    val before = items.toList()
    fails { (items as MutableList<T>).clear() }
    assertEquals(before, items)
}

private fun sample(): BikeState =
    BikeCare.addComponent(
        BikeCare.addComponent(
            BikeCare.create("mtb-29", "MTB Aro 29", 1200),
            "Corrente", 1000, 0, 150
        ),
        "Freios", 500, 800, 100
    )

fun main() {
    val tests = linkedMapOf<String, () -> Unit>(
        "service history cannot be newer than the forecast baseline" to {
            val serviced = BikeCare.recordService(sample(), "2026-11-08", "Corrente")
            val snapshot = BikeCare.toTsv(serviced)
            val damaged = snapshot.replace(
                "COMPONENT\tCorrente\t1000\t1200\t150",
                "COMPONENT\tCorrente\t1000\t0\t150"
            ).replace("SERVICE\t2026-11-08\tCorrente", "SERVICE\t2026-11-08\tCORRENTE")
            fails { BikeCare.fromTsv(damaged) }
            val wrongState = serviced.copy(components = serviced.components.map {
                if (it.name == "Corrente") it.copy(lastServiceKm = 0) else it
            })
            fails { BikeCare.toTsv(wrongState) }
            fails { BikeCare.forecast(wrongState) }
            assertEquals(2200L, BikeCare.forecast(BikeCare.fromTsv(snapshot))
                .single { it.name == "Corrente" }.dueKm)
        },
        "create profile" to {
            val bike = BikeCare.create("a", "Bicicleta", 0)
            assertEquals(0L, bike.odometerKm)
            assertEquals(0, bike.components.size)
        },
        "service updates only the matching component after TSV restore" to {
            val snapshot = "BIKECARE\t1\nBIKE\ta\tBike\t100\n" +
                "COMPONENT\tPino I\t80\t0\t10\nCOMPONENT\tPino ı\t90\t0\t10\n"
            val loaded = BikeCare.fromTsv(snapshot)
            val updated = BikeCare.recordService(loaded, "2026-11-08", " PINO ı ")
            assertEquals("Pino ı", updated.services.single().component)
            assertEquals(listOf(0L, 100L), updated.components.map { it.lastServiceKm })
            assertEquals(listOf(0L, 0L), loaded.components.map { it.lastServiceKm })
            assertEquals(updated, BikeCare.fromTsv(BikeCare.toTsv(updated)))
        },
        "snapshot component names with surrounding spaces keep their exact identity" to {
            val snapshot = "BIKECARE\t1\nBIKE\ta\tBike\t100\n" +
                "COMPONENT\tCorrente\t80\t0\t10\nCOMPONENT\t Corrente \t90\t0\t10\n"
            val loaded = BikeCare.fromTsv(snapshot)
            assertEquals(snapshot, BikeCare.toTsv(loaded))
            val updated = BikeCare.recordService(loaded, "2026-11-08", " CORRENTE ")
            assertEquals(" Corrente ", updated.services.single().component)
            assertEquals(listOf(0L, 100L), updated.components.map { it.lastServiceKm })
            assertEquals(listOf(0L, 0L), loaded.components.map { it.lastServiceKm })
            assertEquals(updated, BikeCare.fromTsv(BikeCare.toTsv(updated)))
            assertEquals(listOf("Corrente"), BikeCare.removeComponent(loaded, " Corrente ").components.map { it.name })
            assertEquals(listOf(" Corrente "), BikeCare.removeComponent(loaded, "CORRENTE").components.map { it.name })
            fails { BikeCare.removeComponent(updated, " CORRENTE ") }
            // Unmatched padding must not silently select a different component.
            fails { BikeCare.removeComponent(loaded, "  CORRENTE ") }
            fails { BikeCare.recordService(loaded, "2026-11-08", "  CORRENTE ") }
        },
        "snapshot component with surrounding spaces remains addressable when no trimmed name exists" to {
            val snapshot = "BIKECARE\t1\nBIKE\ta\tBike\t100\nCOMPONENT\t Pneu \t80\t0\t10\n"
            val loaded = BikeCare.fromTsv(snapshot)
            val updated = BikeCare.recordService(loaded, "2026-11-08", " PNEU ")
            assertEquals(" Pneu ", updated.services.single().component)
            assertEquals(100L, updated.components.single().lastServiceKm)
            assertEquals(0, BikeCare.removeComponent(loaded, " PNEU ").components.size)
            assertEquals(snapshot, BikeCare.toTsv(loaded))
            // Preserve convenience lookup of ordinary names with padded input.
            assertEquals("Corrente", BikeCare.recordService(sample(), "2026-11-08", " CORRENTE ").services.single().component)
        },
        "invalid component lookup never selects a component or exposes supplied text" to {
            val bike = sample()
            val snapshot = BikeCare.toTsv(bike)
            for (invalid in listOf("\tCorrente", "Corrente\n", "\u001bCorrente", "Corrente\u007f", "Corrente\uD83D")) {
                val serviceError = runCatching {
                    BikeCare.recordService(bike, "2026-11-08", invalid)
                }.exceptionOrNull()
                check(serviceError is IllegalArgumentException && !(serviceError.message ?: "").contains(invalid))
                val removeError = runCatching { BikeCare.removeComponent(bike, invalid) }.exceptionOrNull()
                check(removeError is IllegalArgumentException && !(removeError.message ?: "").contains(invalid))
            }
            val unknown = "componente fictício reservado"
            val error = runCatching { BikeCare.removeComponent(bike, unknown) }.exceptionOrNull()
            check(error is IllegalArgumentException && !(error.message ?: "").contains(unknown))
            assertEquals(snapshot, BikeCare.toTsv(bike))
        },
        "service history does not prevent removing a distinct component" to {
            val bare = BikeCare.create("a", "Bike", 100)
            val withParts = BikeCare.addComponent(BikeCare.addComponent(bare, "Pino ı", 80), "Pino I", 90)
            val serviced = BikeCare.recordService(withParts, "2026-11-08", "Pino ı")
            val removed = BikeCare.removeComponent(serviced, "PINO I")
            assertEquals(listOf("Pino ı"), removed.components.map { it.name })
            assertEquals(serviced.services, removed.services)
            fails { BikeCare.removeComponent(removed, "Pino ı") }
        },
        "new rides and services preserve the chronology of the shared odometer" to {
            val ridden = BikeCare.recordRide(sample(), "2026-11-08", 50)
            val before = BikeCare.toTsv(ridden)
            fails { BikeCare.recordService(ridden, "2026-11-07", "Corrente") }
            assertEquals(before, BikeCare.toTsv(ridden))
            val serviced = BikeCare.recordService(ridden, "2026-11-10", "Corrente")
            val restored = BikeCare.fromTsv(BikeCare.toTsv(serviced))
            fails { BikeCare.recordRide(restored, "2026-11-09", 30) }
            fails { BikeCare.recordService(restored, "2026-11-09", "Freios") }
            val sameDay = BikeCare.recordRide(restored, "2026-11-10", 30)
            assertEquals(1280L, BikeCare.recordService(sameDay, "2026-11-10", "Freios").services.last().odometerKm)
            assertEquals(restored, BikeCare.fromTsv(BikeCare.toTsv(restored)))
        },
        "reject negative odometer" to {
            fails { BikeCare.create("a", "Bicicleta", -1) }
        },
        "reject control characters" to {
            fails { BikeCare.create("a\tb", "Bicicleta", 0) }
            fails { BikeCare.create("a", "Bici\nquebrada", 0) }
        },
        "snapshot rejects text with unpaired UTF-16 surrogates" to {
            val bike = sample()
            for (invalid in listOf("Bike \uD83D", "\uDC00 componente", "\uD83D- nota")) {
                fails { BikeCare.create("b", invalid, 0) }
                fails { BikeCare.addComponent(bike, invalid, 80) }
                fails { BikeCare.recordService(bike, "2026-11-08", "Corrente", invalid) }
                fails { BikeCare.toTsv(bike.copy(name = invalid)) }
                fails { BikeCare.fromTsv("BIKECARE\t1\nBIKE\tb\t$invalid\t0\n") }
            }
        },
        "valid non-BMP text survives bytes and snapshot import" to {
            var bike = BikeCare.create("fictícia", "Bicicleta 🚲", 0)
            bike = BikeCare.addComponent(bike, "Peça 🔧", 500)
            bike = BikeCare.recordService(bike, "2026-11-08", "Peça 🔧", "Revisão ✅")
            val bytes = BikeCare.toTsv(bike).toByteArray(Charsets.UTF_8)
            assertEquals(bike, BikeCare.fromTsv(bytes.toString(Charsets.UTF_8)))
        },
        "add components" to {
            assertEquals(2, sample().components.size)
            assertEquals("Corrente", sample().components[0].name)
        },
        "reject duplicate components" to {
            fails { BikeCare.addComponent(sample(), "corrente", 200) }
        },
        "reject invalid component intervals" to {
            fails { BikeCare.addComponent(sample(), "Pneu", 0) }
            fails { BikeCare.addComponent(sample(), "Pneu", 100, 1300) }
            fails { BikeCare.addComponent(sample(), "Pneu", 100, 0, -1) }
        },
        "sort overdue before upcoming" to {
            val items = BikeCare.forecast(sample())
            assertEquals("Corrente", items[0].name)
            assertEquals(-200L, items[0].remainingKm)
            assertEquals(DueStatus.OVERDUE, items[0].status)
            assertEquals(DueStatus.DUE_SOON, items[1].status)
        },
        "record ride advances odometer" to {
            val bike = BikeCare.recordRide(sample(), "2026-11-08", 80)
            assertEquals(1280L, bike.odometerKm)
            assertEquals(80L, bike.rides.single().distanceKm)
        },
        "record ride does not mutate old state" to {
            val original = sample()
            val updated = BikeCare.recordRide(original, "2026-11-08", 80)
            assertEquals(1200L, original.odometerKm)
            assertEquals(1280L, updated.odometerKm)
        },
        "reject invalid ride distances" to {
            fails { BikeCare.recordRide(sample(), "2026-11-08", 0) }
            fails { BikeCare.recordRide(sample(), "2026-11-08", 1001) }
        },
        "reject invalid dates" to {
            fails { BikeCare.recordRide(sample(), "2026-02-29", 20) }
            fails { BikeCare.recordRide(sample(), "08/11/2026", 20) }
            BikeCare.recordRide(sample(), "2028-02-29", 20)
        },
        "reject backwards ride dates" to {
            val bike = BikeCare.recordRide(sample(), "2026-11-08", 30)
            fails { BikeCare.recordRide(bike, "2026-11-07", 30) }
        },
        "record service resets forecast" to {
            val bike = BikeCare.recordService(sample(), "2026-11-08", "corrente", "Lubrificada")
            val chain = BikeCare.forecast(bike).first { it.name == "Corrente" }
            assertEquals(1000L, chain.remainingKm)
            assertEquals(DueStatus.OK, chain.status)
            assertEquals("Lubrificada", bike.services.single().note)
        },
        "reject unknown service" to {
            fails { BikeCare.recordService(sample(), "2026-11-08", "Motor") }
        },
        "remove component without history" to {
            val bike = BikeCare.removeComponent(sample(), "freios")
            assertEquals(1, bike.components.size)
        },
        "preserve maintenance history on remove" to {
            val bike = BikeCare.recordService(sample(), "2026-11-08", "Corrente")
            fails { BikeCare.removeComponent(bike, "Corrente") }
        },
        "preview newly overdue and due soon" to {
            val bike = BikeCare.addComponent(
                BikeCare.create("x", "Bike", 100),
                "Pneu", 200, 0, 50
            )
            val preview = BikeCare.previewRide(bike, 120)
            assertEquals(220L, preview.projectedKm)
            assertEquals(listOf("Pneu"), preview.newlyOverdue)
        },
        "preview does not change state" to {
            val bike = sample()
            BikeCare.previewRide(bike, 80)
            assertEquals(1200L, bike.odometerKm)
        },
        "statistics count rides and services" to {
            var bike = BikeCare.recordRide(sample(), "2026-11-08", 50)
            bike = BikeCare.recordRide(bike, "2026-11-09", 100)
            bike = BikeCare.recordService(bike, "2026-11-09", "Corrente")
            val stats = BikeCare.stats(bike)
            assertEquals(2, stats.rideCount)
            assertEquals(150L, stats.riddenKm)
            assertEquals(100L, stats.longestRideKm)
            assertEquals(75.0, stats.averageRideKm)
            assertEquals(1, stats.serviceCount)
        },
        "history statistics include only recorded events within both inclusive dates" to {
            var bike = BikeCare.recordRide(sample(), "2026-12-30", 40)
            bike = BikeCare.recordService(bike, "2026-12-30", "Corrente")
            bike = BikeCare.recordRide(bike, "2026-12-31", 60)
            bike = BikeCare.recordService(bike, "2026-12-31", "Freios", "nota fictícia")
            bike = BikeCare.recordRide(bike, "2027-01-01", 20)
            bike = BikeCare.recordService(bike, "2027-01-01", "Corrente")
            bike = BikeCare.recordRide(bike, "2027-01-02", 30)
            val original = BikeCare.toTsv(bike)
            val restored = BikeCare.fromTsv(original)
            val report = BikeCare.historyStats(restored, "2026-12-31", "2027-01-01")
            assertEquals(BikeHistoryStats(2, 80L, 60L, 40.0, 2), report)
            assertEquals(BikeHistoryStats(1, 20L, 20L, 20.0, 1),
                BikeCare.historyStats(restored, "2027-01-01", "2027-01-01"))
            assertEquals(BikeHistoryStats(0, 0L, 0L, 0.0, 0),
                BikeCare.historyStats(restored, "2027-01-03", "2027-01-31"))
            assertEquals(original, BikeCare.toTsv(restored))
        },
        "history statistics permit service-only days and reject invalid date ranges" to {
            val bike = BikeCare.recordService(sample(), "2028-02-29", "Corrente")
            assertEquals(BikeHistoryStats(0, 0L, 0L, 0.0, 1),
                BikeCare.historyStats(bike, "2028-02-29", "2028-02-29"))
            fails { BikeCare.historyStats(bike, "2028-03-01", "2028-02-29") }
            fails { BikeCare.historyStats(bike, "2027-02-29", "2028-02-29") }
            fails { BikeCare.historyStats(bike, "2028-02-29", "2028-02-30") }
            fails { BikeCare.historyStats(bike.copy(odometerKm = -1), "2028-02-29", "2028-02-29") }
        },
        "empty statistics" to {
            val stats = BikeCare.stats(BikeCare.create("x", "Bike", 0))
            assertEquals(0.0, stats.averageRideKm)
            assertEquals(0, stats.rideCount)
        },
        "TSV roundtrip" to {
            var bike = BikeCare.recordRide(sample(), "2026-11-08", 40)
            bike = BikeCare.recordService(bike, "2026-11-08", "Corrente")
            assertEquals(bike, BikeCare.fromTsv(BikeCare.toTsv(bike)))
        },
        "library operations protect their returned histories" to {
            val initial = sample()
            val ridden = BikeCare.recordRide(initial, "2026-11-08", 40)
            val serviced = BikeCare.recordService(ridden, "2026-11-08", "Corrente")
            val reduced = BikeCare.removeComponent(serviced, "Freios")
            assertListCannotBeCleared(initial.components)
            assertListCannotBeCleared(ridden.rides)
            assertListCannotBeCleared(serviced.components)
            assertListCannotBeCleared(serviced.services)
            assertListCannotBeCleared(reduced.components)
            assertEquals(2, serviced.components.size)
        },
        "commands detach histories supplied by the caller" to {
            val components = BikeCare.recordService(sample(), "2026-11-08", "Corrente").components.toMutableList()
            val rides = mutableListOf(RideEntry("2026-11-08", 40, 1240))
            val services = mutableListOf(ServiceEntry("2026-11-08", "Corrente", 1200, "Revisada"))
            val supplied = sample().copy(
                odometerKm = 1240, components = components, rides = rides, services = services
            )
            val updated = BikeCare.recordRide(supplied, "2026-11-09", 20)
            val snapshot = BikeCare.toTsv(updated)
            components.clear()
            rides.clear()
            services.clear()
            assertEquals(2, updated.components.size)
            assertEquals(2, updated.rides.size)
            assertEquals(1, updated.services.size)
            assertEquals(snapshot, BikeCare.toTsv(updated))
        },
        "imported snapshot histories cannot be changed in place" to {
            val ridden = BikeCare.recordRide(sample(), "2026-11-08", 40)
            val serviced = BikeCare.recordService(ridden, "2026-11-08", "Corrente")
            val snapshot = BikeCare.toTsv(serviced)
            val restored = BikeCare.fromTsv(snapshot)
            assertListCannotBeCleared(restored.components)
            assertListCannotBeCleared(restored.rides)
            assertListCannotBeCleared(restored.services)
            assertEquals(snapshot, BikeCare.toTsv(restored))
        },
        "TSV rejects oversized maintenance snapshot" to {
            val large = "BIKECARE\\t1\\nBIKE\\tx\\tBike\\t0\\n" + " ".repeat(1_000_001)
            fails { BikeCare.fromTsv(large) }
            check(BikeCare.fromTsv(BikeCare.toTsv(sample())).id == "mtb-29")
        },
        "TSV export accepts exactly one million UTF-8 bytes and rejects one more" to {
            val initial = BikeCare.addComponent(BikeCare.create("x", "Bike", 0), "Corrente", 100)
            val note = "á".repeat(199)
            val entry = ServiceEntry("2026-11-08", "Corrente", 0, note)
            val headerBytes = BikeCare.toTsv(initial).toByteArray(Charsets.UTF_8).size
            val rowBytes = "SERVICE\t2026-11-08\tCorrente\t0\t$note\n".toByteArray(Charsets.UTF_8).size
            val lastPrefixBytes = "SERVICE\t2026-11-08\tCorrente\t0\t\n".length
            val fullRows = (1_000_000 - headerBytes - lastPrefixBytes) / rowBytes
            val tailBytes = 1_000_000 - headerBytes - fullRows * rowBytes - lastPrefixBytes
            val tail = "á".repeat(tailBytes / 2) + "a".repeat(tailBytes % 2)
            val exact = initial.copy(services = List(fullRows) { entry } + entry.copy(note = tail))
            val tsv = BikeCare.toTsv(exact)
            assertEquals(1_000_000, tsv.toByteArray(Charsets.UTF_8).size)
            assertEquals(exact, BikeCare.fromTsv(tsv))
            val tooLarge = exact.copy(services = exact.services.dropLast(1) + entry.copy(note = tail + "a"))
            fails { BikeCare.toTsv(tooLarge) }
            fails { BikeCare.fromTsv(tsv.dropLast(1) + "a\n") }
        },
        "TSV rejects blank rows hidden between records" to {
            val good = BikeCare.toTsv(sample())
            val corrupt = good.replace("BIKE\t", "\nBIKE\t")
            fails { BikeCare.fromTsv(corrupt) }
            fails { BikeCare.fromTsv(good + "\n") }
            assertEquals(sample(), BikeCare.fromTsv(good))
        },
        "TSV rejects unknown version" to {
            fails { BikeCare.fromTsv("BIKECARE\t99\n") }
        },
        "TSV rejects unknown record" to {
            fails { BikeCare.fromTsv("BIKECARE\t1\nBIKE\tx\tBike\t0\nHACK\t1\n") }
        },
        "malformed snapshot numbers report line and field without disclosing raw values" to {
            val valid = "BIKECARE\t1\nBIKE\tx\tBike\t100\n" +
                "COMPONENT\tItem A\t100\t100\t10\n" +
                "RIDE\t2026-11-08\t10\t100\n" +
                "SERVICE\t2026-11-08\tItem A\t100\tNota fictícia\n"
            val original = BikeCare.fromTsv(valid)
            val marker = "FICTICIO_RESERVADO\u001b"
            val targets = listOf(
                Triple(2, 3, "odometro_km"),
                Triple(3, 2, "intervalo_km"),
                Triple(3, 3, "ultima_km"),
                Triple(3, 4, "aviso_km"),
                Triple(4, 2, "distancia_km"),
                Triple(4, 3, "odometro_km"),
                Triple(5, 3, "odometro_km")
            )
            for ((line, column, field) in targets) {
                val rows = valid.lines().toMutableList()
                val fields = rows[line - 1].split('\t').toMutableList()
                for (invalid in listOf(marker, "9223372036854775808", "")) {
                    fields[column] = invalid
                    rows[line - 1] = fields.joinToString("\t")
                    val error = runCatching {
                        BikeCare.fromTsv(rows.joinToString("\n"))
                    }.exceptionOrNull()
                    check(error is IllegalArgumentException)
                    assertEquals("Linha $line: $field deve ser um inteiro de 64 bits", error.message)
                    check(error.cause == null)
                }
            }
            assertEquals(valid, BikeCare.toTsv(original))
        },
        "invalid civil dates do not echo a rejected value" to {
            val invalidDate = "2026-02-30"
            val bike = BikeCare.create("id", "Bike", 0)
            val failure = runCatching { BikeCare.recordRide(bike, invalidDate, 10) }.exceptionOrNull()
            check(failure is IllegalArgumentException)
            assertEquals("Data inválida", failure.message)
            check(failure.cause == null)
            val invalid = "BIKECARE\t1\nBIKE\tid\tBike\t10\nRIDE\t$invalidDate\t10\t10\n"
            val error = runCatching { BikeCare.fromTsv(invalid) }.exceptionOrNull()
            check(error is IllegalArgumentException)
            assertEquals("Data inválida", error.message)
            check(error.cause == null)
            assertEquals(0L, bike.odometerKm)
        },
        "TSV rejects invalid numeric fields" to {
            fails { BikeCare.fromTsv("BIKECARE\t1\nBIKE\tx\tBike\tnan\n") }
        },
        "TSV rejects malformed ride history" to {
            fails {
                BikeCare.fromTsv(
                    "BIKECARE\t1\nBIKE\tx\tBike\t10\nRIDE\t2026-11-08\t50\t10\n"
                )
            }
        },
        "reject imported odometer jumps inconsistent with ride distance" to {
            val corrupted = "BIKECARE\t1\nBIKE\tx\tBike\t100\n" +
                "RIDE\t2026-11-08\t40\t40\n" +
                "RIDE\t2026-11-09\t50\t100\n"
            fails { BikeCare.fromTsv(corrupted) }
        },
        "reject imported first ride larger than its odometer" to {
            val corrupted = "BIKECARE\t1\nBIKE\tx\tBike\t100\n" +
                "RIDE\t2026-11-08\t50\t20\n"
            fails { BikeCare.fromTsv(corrupted) }
        },
        "reject snapshot with an unexplained gap after the last ride" to {
            val input = "BIKECARE\t1\nBIKE\tx\tBike\t150\n" +
                "RIDE\t2026-11-08\t10\t110\n"
            val error = runCatching { BikeCare.fromTsv(input) }.exceptionOrNull()
            check(error is IllegalArgumentException && error.message!!.contains("último pedal"))
            val consistent = BikeCare.recordRide(
                BikeCare.create("x", "Bike", 100), "2026-11-08", 10
            )
            fails { BikeCare.toTsv(consistent.copy(odometerKm = 150)) }
            assertEquals(120L, BikeCare.previewRide(consistent, 10).projectedKm)
            val loaded = BikeCare.fromTsv(BikeCare.toTsv(consistent))
            assertEquals(120L, BikeCare.recordRide(loaded, "2026-11-09", 10).odometerKm)
        },
        "allow positive initial odometer in a snapshot without rides" to {
            val initial = BikeCare.create("x", "Bike", 150)
            val loaded = BikeCare.fromTsv(BikeCare.toTsv(initial))
            assertEquals(initial, loaded)
            assertEquals(160L, BikeCare.recordRide(loaded, "2026-11-08", 10).odometerKm)
        },
        "accept first ride with previously accumulated mileage" to {
            val bike = BikeCare.recordRide(
                BikeCare.create("x", "Bike", 1200), "2026-11-08", 80
            )
            assertEquals(bike, BikeCare.fromTsv(BikeCare.toTsv(bike)))
        },
        "monthly mileage groups rides across calendar months" to {
            var bike = BikeCare.create("x", "Bike", 0)
            bike = BikeCare.recordRide(bike, "2026-10-31", 40)
            bike = BikeCare.recordRide(bike, "2026-11-01", 50)
            bike = BikeCare.recordRide(bike, "2026-11-05", 10)
            val monthly = BikeCare.monthlyMileage(bike)
            assertEquals(listOf("2026-10", "2026-11"), monthly.keys.toList())
            assertEquals(40L, monthly["2026-10"])
            assertEquals(60L, monthly["2026-11"])
            check(BikeCare.summary(bike).contains("Pedais em 2026-11: 60 km"))
            assertEquals(100L, bike.odometerKm)
        },
        "imported ride history rejects dates out of order" to {
            var bike = BikeCare.create("x", "Bike", 0)
            bike = BikeCare.recordRide(bike, "2026-10-31", 40)
            bike = BikeCare.recordRide(bike, "2026-11-01", 50)
            val corrupted = BikeCare.toTsv(bike).replace(
                "RIDE\t2026-11-01\t50\t90", "RIDE\t2026-09-01\t50\t90"
            )
            fails { BikeCare.fromTsv(corrupted) }
            assertEquals("2026-11-01", bike.rides.last().date)
        },
        "snapshot preserves valid surrounding spaces in public state fields" to {
            val bike = BikeState(" id ", " Bike ", 100)
            assertEquals(bike, BikeCare.fromTsv(BikeCare.toTsv(bike)))
            val input = "BIKECARE\t1\nBIKE\t id \t Bike \t100\n"
            assertEquals(input, BikeCare.toTsv(BikeCare.fromTsv(input)))
        },
        "domain and snapshot reject ISO control characters" to {
            for (control in listOf('\u001b', '\u007f', '\u009b')) {
                val name = "Item${control}31m"
                fails { BikeCare.create("id", name, 0) }
                fails { BikeCare.addComponent(BikeCare.create("id", "Bike", 0), name, 100) }
                fails { BikeCare.fromTsv("BIKECARE\t1\nBIKE\tid\t$name\t0\n") }
            }
        },
        "summary escapes direction controls and line separators without rewriting legacy snapshots" to {
            val controls = listOf('\u061c', '\u200e', '\u200f', '\u2028', '\u2029',
                '\u202a', '\u202b', '\u202c', '\u202d', '\u202e', '\u2066', '\u2067', '\u2068', '\u2069')
            for (mark in controls) {
                val state = BikeCare.addComponent(
                    BikeCare.create("id${mark}a", "Nome${mark} fictício 👩‍🔧 العربية", 10),
                    "Peça${mark} fictícia", 100
                )
                val snapshot = BikeCare.toTsv(state)
                val restored = BikeCare.fromTsv(snapshot)
                val escaped = "\\u" + mark.code.toString(16).padStart(4, '0')
                val summary = BikeCare.summary(restored)
                check(mark !in summary) { "Raw presentation control in summary" }
                check(summary.contains("Bicicleta: Nome${escaped} fictício 👩‍🔧 العربية (id${escaped}a)"))
                check(summary.contains("Peça${escaped} fictícia:"))
                assertEquals(snapshot, BikeCare.toTsv(restored))
                assertEquals(state, restored)
            }
        },
        "summary is readable" to {
            val text = BikeCare.summary(sample())
            check(text.contains("MTB Aro 29"))
            check(text.contains("Corrente"))
            check(text.contains("vencidos"))
        }
    )
    var failures = 0
    for ((name, test) in tests) {
        try {
            test()
            println("[OK] $name")
        } catch (error: Throwable) {
            failures++
            System.err.println("[FAIL] $name: ${error.message}")
        }
    }
    println("${tests.size} testes; $failures falhas")
    check(failures == 0) { "$failures testes falharam" }
}
