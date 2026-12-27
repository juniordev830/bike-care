import java.time.LocalDate

/** Offline maintenance model. All commands return a new immutable state. */
data class BikeComponent(
    val name: String,
    val intervalKm: Long,
    val lastServiceKm: Long,
    val warningKm: Long = 100
)

data class RideEntry(val date: String, val distanceKm: Long, val odometerKm: Long)
data class ServiceEntry(val date: String, val component: String, val odometerKm: Long, val note: String)

data class BikeState(
    val id: String,
    val name: String,
    val odometerKm: Long,
    val components: List<BikeComponent> = emptyList(),
    val rides: List<RideEntry> = emptyList(),
    val services: List<ServiceEntry> = emptyList()
)

enum class DueStatus { OVERDUE, DUE_SOON, OK }
data class DueItem(val name: String, val dueKm: Long, val remainingKm: Long, val status: DueStatus)
data class RidePreview(val projectedKm: Long, val newlyOverdue: List<String>, val newlyDueSoon: List<String>)
data class BikeStats(
    val rideCount: Int,
    val riddenKm: Long,
    val longestRideKm: Long,
    val averageRideKm: Double,
    val serviceCount: Int,
    val overdueCount: Int
)

/** Historical aggregate, without component names, notes or initial odometer. */
data class BikeHistoryStats(
    val rideCount: Int,
    val riddenKm: Long,
    val longestRideKm: Long,
    val averageRideKm: Double,
    val serviceCount: Int
)

object BikeCare {
    private const val MAX_SNAPSHOT_BYTES = 1_000_000

    // Match the existing snapshot and CLI identity rules, without changing stored spelling.
    private fun componentKey(name: String): String = name.lowercase()

    // Kotlin's List interface is read-only, but its usual backing lists can
    // still be mutated by Java callers. Published histories must reject writes.
    private fun immutableHistories(state: BikeState): BikeState = state.copy(
        components = java.util.List.copyOf(state.components),
        rides = java.util.List.copyOf(state.rides),
        services = java.util.List.copyOf(state.services)
    )

    private fun validatedResult(state: BikeState): BikeState = validate(immutableHistories(state))
    fun create(id: String, name: String, odometerKm: Long): BikeState {
        checkText(id, "ID", 40)
        checkText(name, "Nome", 100)
        require(odometerKm >= 0) { "Odômetro negativo" }
        return BikeState(id.trim(), name.trim(), odometerKm)
    }

    fun validate(state: BikeState): BikeState {
        checkText(state.id, "ID", 40)
        checkText(state.name, "Nome", 100)
        require(state.odometerKm >= 0) { "Odômetro negativo" }
        val componentsByName = mutableMapOf<String, BikeComponent>()
        state.components.forEach {
            checkText(it.name, "Componente", 100)
            require(componentsByName.putIfAbsent(componentKey(it.name), it) == null) { "Componente repetido" }
            require(it.intervalKm > 0 && it.warningKm >= 0) { "Intervalo inválido" }
            require(it.lastServiceKm in 0..state.odometerKm) { "Último serviço inválido" }
            Math.addExact(it.lastServiceKm, it.intervalKm)
        }
        var lastOdometer = 0L
        var lastRideDate: String? = null
        var totalRidden = 0L
        state.rides.forEachIndexed { index, ride ->
            checkDate(ride.date)
            require(lastRideDate?.let { previous -> ride.date >= previous } ?: true) {
                "Histórico de pedais com datas fora de ordem"
            }
            lastRideDate = ride.date
            require(ride.distanceKm in 1..1000) { "Distância inválida" }
            require(ride.odometerKm in 0..state.odometerKm && ride.odometerKm > lastOdometer) {
                "Histórico de pedais fora de ordem"
            }
            // The initial odometer may include distance before tracking began.
            // After the first entry, each snapshot must advance by exactly its ride distance.
            require(
                if (index == 0) ride.odometerKm >= ride.distanceKm
                else ride.odometerKm - lastOdometer == ride.distanceKm
            ) { "Odômetro inconsistente com distância do pedal" }
            lastOdometer = ride.odometerKm
            totalRidden = Math.addExact(totalRidden, ride.distanceKm)
        }
        require(totalRidden <= state.odometerKm) { "Pedais excedem odômetro" }
        state.services.forEach {
            checkDate(it.date)
            checkText(it.component, "Componente", 100)
            checkOptionalText(it.note, "Observação", 200)
            require(it.odometerKm in 0..state.odometerKm) { "Serviço com odômetro inválido" }
            val component = requireNotNull(componentsByName[componentKey(it.component)]) {
                "Serviço de componente desconhecido"
            }
            require(it.odometerKm <= component.lastServiceKm) {
                "Último serviço do componente anterior ao histórico de manutenção"
            }
        }
        return state
    }

    fun addComponent(
        state: BikeState,
        name: String,
        intervalKm: Long,
        lastServiceKm: Long = state.odometerKm,
        warningKm: Long = 100
    ): BikeState {
        validate(state)
        checkText(name, "Componente", 100)
        require(state.components.none { componentKey(it.name) == componentKey(name.trim()) }) {
            "Componente repetido"
        }
        val updated = state.components + BikeComponent(name.trim(), intervalKm, lastServiceKm, warningKm)
        return validatedResult(state.copy(components = updated))
    }

    fun removeComponent(state: BikeState, name: String): BikeState {
        validate(state)
        val item = find(state, name)
        require(state.services.none { componentKey(it.component) == componentKey(item.name) }) {
            "Não pode remover componente com histórico"
        }
        val updated = state.components.filterNot { it.name == item.name }
        return validatedResult(state.copy(components = updated))
    }

    // New entries use the current odometer, so they cannot predate an event
    // already recorded. Existing snapshots remain readable without rewriting.
    private fun checkHistoryDate(state: BikeState, date: String, event: String) {
        checkDate(date)
        require(state.rides.lastOrNull()?.let { date >= it.date } ?: true) {
            "Data de $event anterior à última data de pedal"
        }
        require(state.services.none { date < it.date }) {
            "Data de $event anterior à última data de manutenção"
        }
    }

    fun recordRide(state: BikeState, date: String, distanceKm: Long): BikeState {
        validate(state)
        checkHistoryDate(state, date, "pedal")
        require(distanceKm in 1..1000) { "Distância inválida" }
        val next = Math.addExact(state.odometerKm, distanceKm)
        return validatedResult(state.copy(
            odometerKm = next,
            rides = state.rides + RideEntry(date, distanceKm, next)
        ))
    }

    fun recordService(state: BikeState, date: String, name: String, note: String = ""): BikeState {
        validate(state)
        checkHistoryDate(state, date, "manutenção")
        checkOptionalText(note, "Observação", 200)
        val item = find(state, name)
        val updatedComponents = state.components.map {
            if (it.name == item.name) it.copy(lastServiceKm = state.odometerKm) else it
        }
        val updatedServices = state.services + ServiceEntry(date, item.name, state.odometerKm, note.trim())
        return validatedResult(state.copy(
            components = updatedComponents,
            services = updatedServices
        ))
    }

    fun forecast(state: BikeState): List<DueItem> {
        validate(state)
        return state.components.map {
            val due = Math.addExact(it.lastServiceKm, it.intervalKm)
            val remaining = due - state.odometerKm
            val status = when {
                remaining < 0 -> DueStatus.OVERDUE
                remaining <= it.warningKm -> DueStatus.DUE_SOON
                else -> DueStatus.OK
            }
            DueItem(it.name, due, remaining, status)
        }.sortedWith(compareBy<DueItem> { it.remainingKm }.thenBy { it.name })
    }

    fun previewRide(state: BikeState, distanceKm: Long): RidePreview {
        validate(state)
        require(distanceKm in 1..1000) { "Distância de simulação inválida" }
        val projected = Math.addExact(state.odometerKm, distanceKm)
        val before = forecast(state).associateBy { it.name }
        val after = forecast(state.copy(odometerKm = projected))
        return RidePreview(
            projected,
            after.filter {
                it.status == DueStatus.OVERDUE && before.getValue(it.name).status != DueStatus.OVERDUE
            }.map { it.name },
            after.filter {
                it.status == DueStatus.DUE_SOON && before.getValue(it.name).status == DueStatus.OK
            }.map { it.name }
        )
    }

    /** Monthly distance chart data, including only recorded rides (not imported odometer). */
    fun monthlyMileage(state: BikeState): Map<String, Long> {
        validate(state)
        val totals = sortedMapOf<String, Long>()
        for (ride in state.rides) {
            val month = ride.date.substring(0, 7)
            totals[month] = Math.addExact(totals[month] ?: 0L, ride.distanceKm)
        }
        return totals
    }

    /** Aggregate recorded events within inclusive civil dates; never modifies state. */
    fun historyStats(state: BikeState, from: String, through: String): BikeHistoryStats {
        checkDate(from)
        checkDate(through)
        require(from <= through) { "Período inicial posterior ao final" }
        validate(state)
        var rideCount = 0
        var distance = 0L
        var longest = 0L
        for (ride in state.rides) {
            if (ride.date < from) continue
            if (ride.date > through) break // validate enforces chronological ride order
            rideCount++
            distance = Math.addExact(distance, ride.distanceKm)
            longest = maxOf(longest, ride.distanceKm)
        }
        // Services in legacy snapshots are not guaranteed to be ordered by date.
        val serviceCount = state.services.count { it.date >= from && it.date <= through }
        return BikeHistoryStats(
            rideCount, distance, longest,
            if (rideCount == 0) 0.0 else distance.toDouble() / rideCount,
            serviceCount
        )
    }

    fun stats(state: BikeState): BikeStats {
        validate(state)
        val distance = state.rides.fold(0L) { total, ride -> Math.addExact(total, ride.distanceKm) }
        return BikeStats(
            state.rides.size, distance, state.rides.maxOfOrNull { it.distanceKm } ?: 0L,
            if (state.rides.isEmpty()) 0.0 else distance.toDouble() / state.rides.size,
            state.services.size, forecast(state).count { it.status == DueStatus.OVERDUE }
        )
    }

    /** Versioned TSV: tabs, newlines and control characters are rejected in user fields. */
    private fun validateSnapshot(state: BikeState): BikeState {
        validate(state)
        require(state.rides.lastOrNull()?.odometerKm?.let { it == state.odometerKm } ?: true) {
            "Odômetro do snapshot difere do odômetro do último pedal"
        }
        return state
    }

    fun toTsv(state: BikeState): String {
        validateSnapshot(state)
        val result = StringBuilder()
        var bytes = 0
        fun appendRow(row: String) {
            // Each exported record is followed by one UTF-8 newline byte.
            checkSnapshotSize(row.length)
            bytes += row.toByteArray(Charsets.UTF_8).size + 1
            checkSnapshotSize(bytes)
            result.append(row).append('\n')
        }
        appendRow("BIKECARE\t1")
        appendRow("BIKE\t${state.id}\t${state.name}\t${state.odometerKm}")
        state.components.forEach {
            appendRow("COMPONENT\t${it.name}\t${it.intervalKm}\t${it.lastServiceKm}\t${it.warningKm}")
        }
        state.rides.forEach {
            appendRow("RIDE\t${it.date}\t${it.distanceKm}\t${it.odometerKm}")
        }
        state.services.forEach {
            appendRow("SERVICE\t${it.date}\t${it.component}\t${it.odometerKm}\t${it.note}")
        }
        return result.toString()
    }

    private fun checkSnapshotSize(bytes: Int) {
        require(bytes <= MAX_SNAPSHOT_BYTES) { "Snapshot TSV excede 1 MB" }
    }

    fun fromTsv(contents: String): BikeState {
        checkSnapshotSize(contents.toByteArray(Charsets.UTF_8).size)
        val rawLines = contents.lines()
        val lines = if (rawLines.lastOrNull() == "") rawLines.dropLast(1) else rawLines
        require(lines.none { it.isEmpty() }) { "Snapshot contém linha vazia inesperada" }
        require(lines.firstOrNull() == "BIKECARE\t1") { "Versão TSV inválida" }
        require(lines.size >= 2) { "Bicicleta ausente" }
        val bike = parseRow(lines[1], "BIKE", 4)
        // The snapshot stores spelling exactly, unlike the convenience factory's
        // trimming behavior. Public BikeState values are valid with surrounding spaces.
        var state = BikeState(bike[1], bike[2], snapshotNumber(bike[3], 2, "odometro_km"))
        val components = mutableListOf<BikeComponent>()
        val rides = mutableListOf<RideEntry>()
        val services = mutableListOf<ServiceEntry>()
        lines.drop(2).forEachIndexed { index, line ->
            val number = index + 3
            when (line.substringBefore('\t')) {
                "COMPONENT" -> {
                    val row = parseRow(line, "COMPONENT", 5)
                    components += BikeComponent(
                        row[1], snapshotNumber(row[2], number, "intervalo_km"),
                        snapshotNumber(row[3], number, "ultima_km"),
                        snapshotNumber(row[4], number, "aviso_km")
                    )
                }
                "RIDE" -> {
                    val row = parseRow(line, "RIDE", 4)
                    rides += RideEntry(
                        row[1], snapshotNumber(row[2], number, "distancia_km"),
                        snapshotNumber(row[3], number, "odometro_km")
                    )
                }
                "SERVICE" -> {
                    val row = parseRow(line, "SERVICE", 5)
                    services += ServiceEntry(
                        row[1], row[2], snapshotNumber(row[3], number, "odometro_km"), row[4]
                    )
                }
                else -> throw IllegalArgumentException("Tipo de registro desconhecido")
            }
        }
        state = state.copy(components = components, rides = rides, services = services)
        return validateSnapshot(immutableHistories(state))
    }

    // Snapshots intentionally preserve original text; escape only the human
    // report to prevent legacy text from reordering or splitting report fields.
    private fun visibleSummaryText(value: String): String = buildString {
        for (character in value) {
            if (character == '\u061C' || character in '\u200E'..'\u200F' ||
                character in '\u2028'..'\u202E' || character in '\u2066'..'\u2069') {
                append("\\u").append(character.code.toString(16).padStart(4, '0'))
            } else {
                append(character)
            }
        }
    }

    fun summary(state: BikeState): String {
        val statistics = stats(state)
        val lines = mutableListOf(
            "Bicicleta: ${visibleSummaryText(state.name)} (${visibleSummaryText(state.id)})",
            "Odômetro: ${state.odometerKm} km",
            "Pedais: ${statistics.rideCount} (${statistics.riddenKm} km)",
            "Serviços: ${statistics.serviceCount}",
            "Componentes vencidos: ${statistics.overdueCount}"
        )
        forecast(state).forEach {
            lines += "${visibleSummaryText(it.name)}: ${it.status} | previsto=${it.dueKm} km | saldo=${it.remainingKm} km"
        }
        monthlyMileage(state).forEach { (month, distance) ->
            lines += "Pedais em $month: $distance km"
        }
        return lines.joinToString("\n", postfix = "\n")
    }

    // Avoid NumberFormatException embedding the original value (possibly a
    // private field or terminal control) in diagnostic messages and causes.
    private fun snapshotNumber(value: String, line: Int, field: String): Long =
        try {
            value.toLong()
        } catch (_: NumberFormatException) {
            throw IllegalArgumentException("Linha $line: $field deve ser um inteiro de 64 bits")
        }

    private fun parseRow(line: String, kind: String, count: Int): List<String> {
        val values = line.split('\t')
        require(values.size == count && values[0] == kind) { "Registro $kind inválido" }
        return values
    }

    private fun find(state: BikeState, name: String): BikeComponent {
        // Validate raw input before convenience trimming; a control character
        // must not disappear and accidentally select another component.
        checkText(name, "Componente", 100)
        // Snapshots retain spelling, including surrounding spaces. Prefer their
        // exact case-insensitive identity before the convenience trim fallback.
        val key = componentKey(name)
        state.components.firstOrNull { componentKey(it.name) == key }?.let { return it }
        val trimmedKey = componentKey(name.trim())
        if (trimmedKey != key) {
            val match = state.components.firstOrNull { componentKey(it.name) == trimmedKey }
            if (match != null) {
                require(state.components.none {
                    it !== match && componentKey(it.name.trim()) == trimmedKey
                }) { "Nome de componente ambíguo; informe a grafia armazenada" }
                return match
            }
        }
        throw IllegalArgumentException("Componente não encontrado")
    }

    private fun checkDate(date: String) {
        require(Regex("\\d{4}-\\d{2}-\\d{2}").matches(date)) { "Data deve usar AAAA-MM-DD" }
        try {
            LocalDate.parse(date)
        } catch (_: java.time.format.DateTimeParseException) {
            throw IllegalArgumentException("Data inválida")
        }
    }

    private fun checkText(value: String, label: String, max: Int) {
        require(value.isNotBlank() && value.trim().length <= max) { "$label inválido" }
        require(value.none { it.isISOControl() }) { "$label contém caracteres de controle" }
        // UTF-8 encoding would silently replace an isolated surrogate.
        var index = 0
        while (index < value.length) {
            val codeUnit = value[index++]
            if (codeUnit.isHighSurrogate()) {
                require(index < value.length && value[index].isLowSurrogate()) {
                    "$label contém caractere Unicode incompleto"
                }
                index++
            } else {
                require(!codeUnit.isLowSurrogate()) {
                    "$label contém caractere Unicode incompleto"
                }
            }
        }
    }

    private fun checkOptionalText(value: String, label: String, max: Int) {
        if (value.isNotEmpty()) checkText(value, label, max)
    }
}
