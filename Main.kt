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
    val path = Path.of(name)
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
        val usage = "Uso: java -jar app.jar KM_ATUAL (componentes.tsv|-) [--ate-km N] [--componente NOME] [--somente-vencidos|--somente-futuros|--somente-no-limite] [--tsv|--resumo|--validar]"
        require(args.size >= 2) { usage }
        var limitKm: Long? = null
        var componentName: String? = null
        var onlyOverdue = false
        var onlyFuture = false
        var onlyDueNow = false
        var tsv = false
        var summary = false
        var validateOnly = false
        var index = 2
        while (index < args.size) {
            when (args[index++]) {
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
                "--validar" -> {
                    require(!validateOnly) { usage }
                    validateOnly = true
                }
                else -> throw IllegalArgumentException(usage)
            }
        }
        require(!validateOnly || (limitKm == null && componentName == null && !onlyOverdue && !onlyFuture &&
            !onlyDueNow && !tsv && !summary)) { usage }
        val currentKm = args[0].toLongOrNull()
            ?: throw IllegalArgumentException("KM_ATUAL deve ser um inteiro de 64 bits")
        require(currentKm >= 0) { "Quilometragem negativa" }
        val input = if (args[1] == "-") System.`in` else openComponentFile(args[1])
        val components = readComponents(input, currentKm)
        if (validateOnly) {
            println("""{"componentes":${components.size}}""")
            return
        }
        val services = forecast(currentKm, components).filter {
            (componentName == null || it.name.lowercase() == componentName) &&
                (!onlyOverdue || it.remainingKm < 0) &&
                (!onlyFuture || it.remainingKm > 0) &&
                (!onlyDueNow || it.remainingKm == 0L) &&
                (limitKm == null || it.remainingKm <= limitKm)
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
