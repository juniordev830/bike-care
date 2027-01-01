import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path

data class Component(val name: String, val lastKm: Long, val intervalKm: Long)
data class Service(val name: String, val dueKm: Long, val remainingKm: Long)
private const val MAX_COMPONENT_INPUT_BYTES = 1_000_000
private fun validComponentName(name: String): Boolean =
    name.isNotBlank() && name.none {
        it.isISOControl() || it == '\u061C' || it in '\u200E'..'\u200F' ||
            it in '\u2028'..'\u202E' || it in '\u2066'..'\u2069'
    }

fun forecast(current: Long, components: List<Component>): List<Service> {
    require(current >= 0) { "Quilometragem negativa" }
    require(components.map { it.name.lowercase() }.distinct().size == components.size) { "Componente repetido" }
    return components.map {
        require(validComponentName(it.name) && it.lastKm in 0..current && it.intervalKm > 0) { "Componente ou intervalo inválido" }
        val due = Math.addExact(it.lastKm, it.intervalKm)
        Service(it.name, due, due - current)
    }.sortedWith(compareBy<Service> { it.remainingKm }.thenBy { it.name })
}

private fun openComponentFile(name: String): InputStream {
    val path = Path.of(name).toAbsolutePath()
    // Check original path components without lexical normalization: a link
    // followed by ".." must not silently allow a different directory.
    var prefix = path.root
    for (index in 0 until path.nameCount - 1) {
        prefix = prefix.resolve(path.getName(index))
        require(Files.isDirectory(prefix, LinkOption.NOFOLLOW_LINKS)) {
            "O TSV deve ser um arquivo regular existente, com diretórios sem links simbólicos"
        }
    }
    require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
        "O TSV deve ser um arquivo regular existente, sem link simbólico"
    }
    // The type check avoids blocking on existing FIFO/device paths. It is
    // not atomic with the open: callers must use a trusted directory.
    return Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
}

private fun readComponents(input: InputStream, currentKm: Long): List<Component> =
    input.use { source ->
        // Read at most one byte beyond the limit, even for standard input.
        val bytes = source.readNBytes(MAX_COMPONENT_INPUT_BYTES + 1)
        require(bytes.size <= MAX_COMPONENT_INPUT_BYTES) { "TSV de componentes excede 1 MB" }
        val contents = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        val rows = contents.lineSequence().mapIndexed { index, line ->
            IndexedValue(index + 1, if (index == 0) line.removePrefix("\uFEFF") else line)
        }.filter { it.value.isNotBlank() }.iterator()
        require(rows.hasNext() && rows.next().value == "componente\tultima_km\tintervalo_km") {
            "Cabeçalho TSV inválido"
        }
        val firstLineByName = mutableMapOf<String, Int>()
        rows.asSequence().map { (line, row) ->
            val cells = row.split('\t')
            require(cells.size == 3) { "Linha $line: Esperadas 3 colunas" }
            require(cells[0].isNotBlank()) { "Linha $line: componente não pode estar vazio" }
            require(validComponentName(cells[0])) { "Linha $line: componente contém caracteres de controle" }
            val lastKm = cells[1].toLongOrNull()
                ?: throw IllegalArgumentException("Linha $line: ultima_km deve ser um inteiro de 64 bits")
            val intervalKm = cells[2].toLongOrNull()
                ?: throw IllegalArgumentException("Linha $line: intervalo_km deve ser um inteiro de 64 bits")
            require(lastKm in 0..currentKm) { "Linha $line: ultima_km deve estar entre 0 e $currentKm" }
            require(intervalKm > 0) { "Linha $line: intervalo_km deve ser maior que zero" }
            require(intervalKm <= Long.MAX_VALUE - lastKm) {
                "Linha $line: intervalo_km excede a quilometragem máxima"
            }
            // Kotlin lowercase() uses invariant case rules, as in BikeCare.validate.
            val firstLine = firstLineByName.putIfAbsent(cells[0].lowercase(), line)
            require(firstLine == null) {
                "Linha $line: Componente repetido (primeira ocorrência na linha $firstLine)"
            }
            Component(cells[0], lastKm, intervalKm)
        }.toList()
    }

// Mark formula-like names as text without changing the numerical columns.
private fun spreadsheetName(name: String): String {
    val first = name.trimStart { it.isWhitespace() || it.isISOControl() || it == '\uFEFF' }.firstOrNull()
    return if (first != null && first in "=+-@＝＋－＠\"") "'$name" else name
}

fun main(args: Array<String>) {
    runCli(args)
    // PrintStream registra falhas de escrita em vez de lançar IOException.
    // Toda conclusão normal, inclusive relatórios e validação, verifica a saída.
    if (System.out.checkError()) {
        System.err.println("Erro: Não foi possível escrever a saída")
        kotlin.system.exitProcess(2)
    }
}

private fun runCli(args: Array<String>) {
    try {
        if (args.contentEquals(arrayOf("--self-test"))) {
            val result = forecast(1200, listOf(Component("Corrente", 0, 1000), Component("Freio", 1100, 500)))
            check(result[0].remainingKm == -200L && result[1].remainingKm == 400L)
            check(runCatching { forecast(1, listOf(Component("x", 2, 1))) }.isFailure)
            check(runCatching { forecast(Long.MAX_VALUE, listOf(Component("x", Long.MAX_VALUE, 1))) }.isFailure)
            println("3 cenários OK"); return
        }
        val usage = "Uso: java -jar app.jar KM_ATUAL (componentes.tsv|-) [--simular-pedal N] [--ate-km N] [--componente NOME] [--somente-vencidos|--somente-futuros|--somente-no-limite] [--tsv|--resumo|--validar|--comparar-pedal|--agenda-km]"
        require(args.size >= 2) { usage }
        var limitKm: Long? = null
        var rideKm: Long? = null
        var componentName: String? = null
        var onlyOverdue = false
        var onlyFuture = false
        var onlyDueNow = false
        var tsv = false
        var summary = false
        var validateOnly = false
        var compareRide = false
        var agendaKm = false
        var index = 2
        while (index < args.size) {
            when (args[index++]) {
                "--simular-pedal" -> {
                    require(rideKm == null && index < args.size && !args[index].startsWith("--")) { usage }
                    rideKm = args[index++].toLongOrNull()?.takeIf { it in 1..1000 }
                        ?: throw IllegalArgumentException("Distância de simulação inválida: informe 1 a 1000 km")
                }
                "--ate-km" -> {
                    require(limitKm == null && index < args.size && !args[index].startsWith("--")) { usage }
                    limitKm = args[index++].toLongOrNull()?.takeIf { it >= 0 }
                        ?: throw IllegalArgumentException("Limite em km inválido: informe um inteiro não negativo")
                }
                "--componente" -> {
                    require(componentName == null && index < args.size &&
                        validComponentName(args[index]) && !args[index].startsWith("--")) { usage }
                    componentName = args[index++].lowercase()
                }
                "--somente-vencidos" -> {
                    require(!onlyOverdue && !onlyFuture && !onlyDueNow) { usage }
                    onlyOverdue = true
                }
                "--somente-futuros" -> {
                    require(!onlyFuture && !onlyOverdue && !onlyDueNow) { usage }
                    onlyFuture = true
                }
                "--somente-no-limite" -> {
                    require(!onlyOverdue && !onlyFuture && !onlyDueNow) { usage }
                    onlyDueNow = true
                }
                "--tsv" -> {
                    require(!tsv && !summary) { usage }
                    tsv = true
                }
                "--resumo" -> {
                    require(!summary && !tsv) { usage }
                    summary = true
                }
                "--comparar-pedal" -> {
                    require(!compareRide) { usage }
                    compareRide = true
                }
                "--agenda-km" -> {
                    require(!agendaKm) { usage }
                    agendaKm = true
                }
                "--validar" -> {
                    require(!validateOnly) { usage }
                    validateOnly = true
                }
                else -> throw IllegalArgumentException(usage)
            }
        }
        require(!validateOnly || (rideKm == null && limitKm == null && componentName == null && !onlyOverdue && !onlyFuture &&
            !onlyDueNow && !tsv && !summary)) { usage }
        require(!compareRide || (rideKm != null && limitKm == null && componentName == null &&
            !onlyOverdue && !onlyFuture && !onlyDueNow && !tsv && !summary && !validateOnly)) { usage }
        require(!agendaKm || (!tsv && !summary && !validateOnly && !compareRide)) { usage }
        val currentKm = args[0].toLongOrNull()
            ?: throw IllegalArgumentException("KM_ATUAL deve ser um inteiro de 64 bits")
        require(currentKm >= 0) { "Quilometragem negativa" }
        val forecastKm = rideKm?.let {
            require(it <= Long.MAX_VALUE - currentKm) { "Quilometragem projetada excede o limite máximo" }
            currentKm + it
        } ?: currentKm
        val input = if (args[1] == "-") System.`in` else openComponentFile(args[1])
        val components = readComponents(input, currentKm)
        if (validateOnly) {
            println("""{"componentes":${components.size}}""")
            return
        }
        if (compareRide) {
            // Both odometers use the same fully validated catalogue. The original
            // due kilometre is unchanged, so compare boundaries directly.
            val current = forecast(currentKm, components)
            fun counts(km: Long): String {
                val overdue = current.count { it.dueKm < km }
                val dueNow = current.count { it.dueKm == km }
                return """{"vencidos":$overdue,"previstos_agora":$dueNow,"futuros":${current.size - overdue - dueNow}}"""
            }
            val newlyDue = current.count { it.dueKm > currentKm && it.dueKm <= forecastKm }
            val newlyOverdue = current.count { it.dueKm >= currentKm && it.dueKm < forecastKm }
            println("""{"total":${current.size},"atual":${counts(currentKm)},"projetado":${counts(forecastKm)},"novos_no_limite_ou_vencidos":$newlyDue,"novos_vencidos":$newlyOverdue}""")
            return
        }
        val services = forecast(forecastKm, components).filter {
            (componentName == null || it.name.lowercase() == componentName) &&
                (!onlyOverdue || it.remainingKm < 0) &&
                (!onlyFuture || it.remainingKm > 0) &&
                (!onlyDueNow || it.remainingKm == 0L) &&
                (limitKm == null || it.remainingKm <= limitKm)
        }
        if (agendaKm) {
            // forecast already orders by remaining distance; group equal
            // deadlines without revealing names or recalculating the odometer.
            val groups = services.groupingBy { it.remainingKm }.eachCount()
            val json = groups.entries.joinToString(",") { (km, count) ->
                """{"saldo_km":$km,"componentes":$count}"""
            }
            println("""{"total":${services.size},"grupos":[$json]}""")
            return
        }
        if (summary) {
            val overdue = services.count { it.remainingKm < 0 }
            val dueNow = services.count { it.remainingKm == 0L }
            val future = services.size - overdue - dueNow
            println("""{"total":${services.size},"vencidos":$overdue,"previstos_agora":$dueNow,"futuros":$future}""")
            return
        }
        if (tsv) println("componente\tprevisto_km\tsaldo_km")
        for (service in services) {
            if (tsv) {
                println("${spreadsheetName(service.name)}\t${service.dueKm}\t${service.remainingKm}")
            } else {
                println("${service.name}\tprevisto=${service.dueKm} km\tsaldo=${service.remainingKm} km")
            }
        }
    } catch (_: CharacterCodingException) {
        System.err.println("Erro: O TSV deve estar codificado em UTF-8 válido")
        kotlin.system.exitProcess(2)
    } catch (_: IOException) {
        System.err.println("Erro: Não foi possível ler o TSV")
        kotlin.system.exitProcess(2)
    } catch (_: InvalidPathException) {
        System.err.println("Erro: Caminho do TSV inválido")
        kotlin.system.exitProcess(2)
    } catch (_: SecurityException) {
        System.err.println("Erro: Não foi possível acessar o TSV")
        kotlin.system.exitProcess(2)
    } catch (e: Exception) { System.err.println("Erro: ${e.message}"); kotlin.system.exitProcess(2) }
}
