# Bike Care

**Navegação** · [Requisitos](#requisitos) · [Interface original preservada](#interface-original-preservada) · [Nova biblioteca de domínio](#nova-biblioteca-de-domínio) · [Código e estudo](docs/ENGENHARIA_REVERSA.md)

Ferramenta local em Kotlin para acompanhar quilometragem e manutenção de bicicletas. A nova biblioteca mantém histórico imutável de pedais, componentes, serviços, alertas de revisão e snapshots TSV. **Intervalos são configurados pelo ciclista e não substituem o manual do fabricante.**

## Como o Bike Care funciona hoje

<!-- mapa-arquitetura: referencia-2026-12-17 -->
```mermaid
flowchart TD
    subgraph MAPA["Fluxo do projeto"]
        user("Uso local<br/>Terminal ou Kotlin")
        subgraph cli["Interface de terminal"]
            input("Arquivo regular, caminho sem links, limite e UTF-8<br/>Main.kt · readComponents")
            forecast("Previsão atual ou após pedal simulado<br/>Main.kt · forecast")
            report("Filtros, agenda por saldo e relatórios<br/>Main.kt · runCli / main")
            input -->|"componentes validados"| forecast
            forecast -->|"prazos e saldos"| report
        end
        subgraph lib["Biblioteca de domínio"]
            api("Pedais, serviços e busca por identidade<br/>BikeCare.kt · BikeCare")
            state("Histórico e odômetro<br/>BikeCare.kt · BikeState")
            query("Alertas, simulação e estatísticas por período<br/>BikeCare.kt · previewRide / historyStats")
            api -->|"retorna novo estado"| state
            state -->|"base das consultas"| query
        end
        subgraph data["Dados locais"]
            list("Lista de componentes<br/>examples/componentes.tsv")
            snap("Snapshot de estado da biblioteca<br/>BikeCare.kt · toTsv / fromTsv")
        end
        subgraph package["Distribuição fonte interna"]
            source("Fontes autorizadas e VERSION")
            bundle("Leitura e reconferência de fontes, ZIP privado<br/>scripts/package_source.py")
            source -->|"confere identidade e versão"| bundle
        end
        user -->|"odômetro e TSV"| input
        user -->|"chamadas Kotlin"| api
        list -->|"exemplo de entrada"| input
        state <-->|"exporta e restaura"| snap
    end

    classDef entry fill:#E7EFFC,stroke:#54779D,color:#172B41,rx:8px,ry:8px
    classDef terminal fill:#DCEBFA,stroke:#54779D,color:#172B41,rx:8px,ry:8px
    classDef domain fill:#DDF0E5,stroke:#51846D,color:#183A2B,rx:8px,ry:8px
    classDef storage fill:#FBE8D7,stroke:#A37549,color:#462E1B,rx:8px,ry:8px
    class user entry
    class input,forecast,report terminal
    class api,state,query domain
    class list,snap,source,bundle storage
    style cli fill:#F1F6FD,stroke:#54779D,color:#172B41,rx:12px,ry:12px
    style lib fill:#EFF8F2,stroke:#51846D,color:#183A2B,rx:12px,ry:12px
    style data fill:#FFF6ED,stroke:#A37549,color:#462E1B,rx:12px,ry:12px
    style MAPA fill:#e4e8fb,stroke:#9b8cba,color:#232642,rx:14,ry:14
```

Há dois fluxos independentes. A [CLI](Main.kt) lê a quilometragem atual e a lista de componentes (por exemplo, [este TSV](examples/componentes.tsv)), calcula os prazos e imprime o resultado, verificando falhas de escrita na saída. A [biblioteca](BikeCare.kt) permite registrar pedais e serviços em um novo estado, consultar o histórico e exportar ou restaurar snapshots. O TSV de componentes da CLI não é o snapshot da biblioteca. Android, Compose e Room aparecem na [proposta de arquitetura](ARQUITETURA.md), não no código implementado.

## Requisitos

JDK 17+ e compilador Kotlin 2.1.0 ou compatível. Não precisa de banco de dados, rede nem dependências externas.

## Interface original preservada

```sh
kotlinc Main.kt -include-runtime -d app.jar
java -jar app.jar 1200 examples/componentes.tsv
java -jar app.jar --self-test
```

Para receber o TSV de outro comando sem gravá-lo em um novo arquivo, use `-`
no lugar do caminho. A entrada padrão segue as mesmas regras de validação,
inclusive para UTF-8 e números de linha:

```sh
java -jar app.jar 1200 - --resumo < examples/componentes.tsv
```

Saída esperada: `{"total":2,"vencidos":1,"previstos_agora":0,"futuros":1}`.

A função `forecast(current, components)` continua funcionando sem alterações.
### Simular um pedal sem alterar os dados

Informe o odômetro **atual** e use `--simular-pedal N` (1 a 1000 km) para
antecipar os saldos após um pedal planejado. Os prazos de manutenção permanecem
iguais; somente o odômetro de referência do relatório é projetado. O arquivo
inteiro é validado contra o odômetro real antes da simulação.

```bash
java -jar app.jar 1200 examples/componentes.tsv --simular-pedal 50
java -jar app.jar 1200 examples/componentes.tsv --simular-pedal 50 --resumo
```

Para comparar somente contagens de todo o cadastro antes e depois da distância
simulada, use `--comparar-pedal` junto de `--simular-pedal`:

```bash
java -jar app.jar 1200 examples/componentes.tsv --simular-pedal 50 --comparar-pedal
```

O JSON contém `total`, os três estados em `atual` e `projetado`,
`novos_no_limite_ou_vencidos` (saldo antes positivo e depois zero ou negativo)
e `novos_vencidos` (saldo antes não negativo e depois negativo).
As contagens podem se sobrepor: um componente que passa diretamente de futuro
para vencido entra nas duas. Não inclui nomes, não grava o TSV, rejeita filtros
e outros formatos, e representa apenas a projeção matemática dos intervalos
cadastrados, não uma avaliação de segurança mecânica.

Compatível com filtros e relatórios (inclusive TSV e resumo sem nomes); todos
os filtros consideram o saldo projetado. Não combina com `--validar`, não
registra pedais nem modifica o TSV. Projeções acima do limite de inteiro de
64 bits são rejeitadas. O cálculo não substitui inspeção ou recomendações do
fabricante.

Use `--ate-km N` para listar somente os componentes cujo saldo de manutenção é
menor ou igual a `N`, incluindo os já vencidos. O limite é um inteiro não negativo.

```sh
java -jar app.jar 1200 examples/componentes.tsv --ate-km 50
```

`--ate-km 0` mostra apenas os componentes vencidos ou com revisão prevista para o
odômetro atual. Se nenhum componente corresponder, a saída fica vazia. O arquivo
de entrada continua sendo validado por inteiro e não sofre alterações.

Use `--componente NOME` para consultar uma peça pelo nome completo, sem
distinguir maiúsculas de minúsculas. Acentos continuam significativos.
O filtro combina com os de situação, `--ate-km`, `--tsv` ou `--resumo`.
Todas as linhas do arquivo continuam sendo validadas. A opção não pode
ser repetida nem usada junto de `--validar`.

```sh
java -jar app.jar 1200 examples/componentes.tsv --componente 'Corrente'
```

Use `--somente-vencidos` para priorizar revisões atrasadas: só aparecem
componentes com saldo negativo. Ao contrário de `--ate-km 0`, o filtro não
inclui uma revisão prevista para a quilometragem atual. Pode ser combinado com
`--ate-km` e `--tsv`; a validação completa do arquivo é mantida.

```sh
java -jar app.jar 1200 examples/componentes.tsv --somente-vencidos --tsv
```

Use `--somente-no-limite` para mostrar apenas as revisões previstas na
quilometragem atual (saldo zero). A opção é exclusiva dos outros filtros
de situação e pode ser combinada com `--tsv` ou `--resumo`.

Use `--somente-futuros` para planejar as próximas revisões sem misturá-las
com as vencidas ou previstas para o odômetro atual. Combine, por exemplo, com
`--ate-km 50` para ver revisões previstas acima do odômetro atual e até 50 km
adiante (inclusive). Funciona com `--tsv` e `--resumo`, mas não pode ser
combinado com `--somente-vencidos`.

Use `--tsv` para exportar a previsão para uma planilha. O relatório contém o
cabeçalho `componente`, `previsto_km`, `saldo_km` e valores de quilometragem
inteiros, sem unidades. Combine com `--ate-km` para exportar apenas as revisões
selecionadas; se não houver correspondências, sai apenas o cabeçalho.

```sh
java -jar app.jar 1200 examples/componentes.tsv --ate-km 50 --tsv > previsao.tsv
```

Use `--resumo` no lugar de `--tsv` para exportar apenas as contagens em JSON:
total selecionado, revisões vencidas, previstas na quilometragem atual e futuras.
A opção respeita os filtros, sem mostrar os nomes dos componentes nem o odômetro.
O TSV original não é alterado.

Para planejar revisões que coincidem na mesma quilometragem, use
`--agenda-km` para agrupar a seleção por saldo exato, em ordem crescente.
Cada grupo apresenta somente `saldo_km` e `componentes`, sem nomes.
Por exemplo, com duas revisões em 30 km, o grupo apresenta
`{"saldo_km":30,"componentes":2}`. O campo `total` soma os grupos;
uma seleção vazia produz `{"total":0,"grupos":[]}`.

```sh
java -jar app.jar 1200 examples/componentes.tsv --agenda-km --ate-km 100
```

Saldos negativos indicam atraso, zero indica prazo atual, positivos indicam
prazo futuro. É possível simular um pedal e usar os mesmos filtros da listagem;
os grupos refletem o saldo projetado. A agenda é exclusiva de outros formatos
e da comparação de pedal. O arquivo inteiro é validado e preservado.
Saldos exatos podem revelar informação de uso e não constituem anonimização
nem recomendação de segurança mecânica.

O relatório prefixa um apóstrofo em nomes que podem ser interpretados como
fórmulas ou como campos entre aspas. A saída sem `--tsv` mantém o nome original.
Ao importar dados de terceiros, selecione o tipo texto na coluna `componente`.

Salve o TSV em UTF-8 (com ou sem BOM). A CLI limita arquivo e entrada
padrão a 1.000.000 de bytes, incluindo o cabeçalho, BOM e quebras de linha.
O tamanho é verificado antes da decodificação; dados excedentes ou UTF-8
inválido são recusados sem alterar o arquivo nem mostrar um relatório
parcial. Caminhos de arquivos devem indicar arquivos regulares existentes,
sem links simbólicos no arquivo ou nos diretórios intermediários; diretórios e FIFOs como entrada são recusados antes da abertura. Os componentes originais do caminho são verificados, inclusive antes de `..`; navegação por diretórios reais permanece permitida.
Erros de acesso ou leitura não reproduzem o caminho informado. Use diretórios
confiáveis: a verificação do tipo não é atômica com a abertura e não impede
trocas concorrentes do caminho. A leitura de stdin explícita continua disponível.
Na CLI, nomes contendo caracteres de controle ISO, inclusive escapes de terminal, controles Unicode de direção bidirecional ou separadores U+2028/U+2029 são recusados antes de qualquer saída. A mesma validação se aplica ao argumento de nome de componente; caracteres de junção (como ZWJ em emojis) continuam aceitos. Essa regra protege a apresentação textual, sem garantir ausência de confusão visual em todos os textos, e não altera o formato dos snapshots da biblioteca. No resumo textual da biblioteca, esses mesmos controles de direção e separadores são representados por sequências visíveis `\uXXXX` em ID, nome e nomes de componentes; os snapshots e identidades permanecem originais para compatibilidade.

Se o TSV tiver colunas ausentes ou números inválidos, o erro indica a linha
física do arquivo, contando as linhas em branco. Nomes de componente vazios ou
só com espaços recebem o mesmo diagnóstico. Para números, também indica a
coluna, inclusive quando a última revisão passa da quilometragem atual,
quando o intervalo não é positivo ou quando a soma excede a faixa de 64 bits. Veja a [especificação](docs/SPEC-DIAGNOSTICO-TSV-COMPONENTES.md).


A CLI verifica também a gravação da saída padrão. Em caso de falha de escrita
(por exemplo, destino cheio ou pipe interrompido), retorna código 2 e um
diagnóstico genérico em stderr. Uma saída parcial já entregue não pode ser
desfeita; só consuma o relatório quando o comando terminar com código 0.
Ao redirecionar a saída, não use o arquivo de entrada como destino.

Para validar o cadastro sem exibir nomes nem gerar previsão, use
`java -jar app.jar 1200 componentes.tsv --validar`. Um cadastro com quatro
componentes retorna `{"componentes":4}`. Também aceita `-` para ler da
entrada padrão e não se combina com filtros ou outros formatos.

## Nova biblioteca de domínio

O arquivo `BikeCare.kt` oferece os seguintes tipos: `BikeState`, `BikeComponent`, `RideEntry`, `ServiceEntry`, `DueItem`, `DueStatus`, `RidePreview`, `BikeStats` e `BikeHistoryStats`.

Para usar a biblioteca pela primeira vez, salve o exemplo completo abaixo
como `ExemploBike.kt` na raiz do clone. Ele usa dados fictícios, simula um
pedal sem alterar o odômetro e testa a exportação e restauração em memória.

```kotlin
fun main() {
    var bike = BikeCare.create("mtb-29", "MTB Aro 29", 1200)
    bike = BikeCare.addComponent(bike, "Corrente", intervalKm = 1000, lastServiceKm = 300)
    bike = BikeCare.addComponent(bike, "Freios", intervalKm = 500, lastServiceKm = 1000)
    bike = BikeCare.recordRide(bike, "2026-11-08", 80)

    val alertas = BikeCare.forecast(bike)
    val simulacao = BikeCare.previewRide(bike, 100)
    val resumo = BikeCare.summary(bike)
    val novembro = BikeCare.historyStats(bike, "2026-11-01", "2026-11-30")
    check(novembro.riddenKm == 80L && novembro.rideCount == 1)
    val snapshot = BikeCare.toTsv(bike)
    val recuperado = BikeCare.fromTsv(snapshot)
    check(recuperado == bike)
    check(simulacao.projectedKm == 1380L)
    println("Componentes previstos: ${alertas.size}")
    println("Odômetro registrado: ${recuperado.odometerKm} km")
    println("Odômetro simulado: ${simulacao.projectedKm} km")
    println(resumo)
}
```

Compile apenas a biblioteca e o exemplo. A CLI de `Main.kt` é independente
e não é necessária para esta execução:

```sh
kotlinc BikeCare.kt ExemploBike.kt -include-runtime -d exemplo-bike.jar
java -jar exemplo-bike.jar
```

A saída começa com 2 componentes previstos, 1280 km registrados e 1380 km
simulados, seguida do resumo da bicicleta. Não é necessário criar um TSV
para experimentar a API; o snapshot do exemplo existe apenas em memória.

As operações retornam um novo `BikeState`, sem modificar o estado anterior.
As listas de componentes, pedais e serviços criadas ou importadas pela biblioteca
não aceitam alterações diretas, inclusive em código Java. Operações que retornam
um novo estado também separam as listas fornecidas pelo chamador. O construtor de
`BikeState` e o método `copy`, quando usados diretamente, não fazem essa cópia.

`recordService` atualiza a quilometragem da última manutenção e registra a ocorrência. Novos pedais e serviços usam o odômetro atual, por isso não podem ter data anterior a um pedal ou serviço já registrado. Registros no mesmo dia são aceitos; snapshots antigos não são reescritos. `removeComponent` impede excluir componentes com histórico de manutenção. `stats` apresenta distância registrada, média por pedal, maior pedal e quantidade de serviços.

Se o histórico contém uma manutenção do componente, seu odômetro não pode
ser maior que a quilometragem de última manutenção usada na previsão. Isso
evita que o snapshot restaure alertas com uma referência anterior ao histórico.

A biblioteca usa a mesma regra do TSV para identificar componentes ao cadastrar, buscar e associar serviços: converte os nomes para minúsculas sem depender do idioma do sistema. A grafia original fica no histórico; caracteres que continuam distintos após a conversão, como `i` e `ı`, não compartilham serviços. Snapshots também conservam espaços externos nos nomes. Ao registrar serviços ou remover componentes, a busca prioriza a grafia armazenada (sem distinguir maiúsculas e minúsculas). Se não houver correspondência, a conveniência de remover os espaços externos da consulta continua disponível para nomes comuns, mas uma correspondência ambígua é recusada. Assim, `" Corrente "` e `"Corrente"` em um snapshot válido não se confundem.
Entradas de busca com controles ou Unicode incompleto são rejeitadas antes do
ajuste de espaços; erros para componentes desconhecidos não repetem o nome
informado.

Na restauração de snapshots, campos numéricos malformados ou fora da faixa
de 64 bits identificam a linha física e o campo, sem reproduzir o valor recebido
nem encadear a exceção original. Datas civis inválidas também são informadas sem
expor o valor rejeitado. Isso reduz a exposição acidental de conteúdo ao registrar
erros; a aplicação chamadora ainda deve proteger snapshots e registros de execução.

Os status de previsão são `OVERDUE` (vencido), `DUE_SOON` (próximo) e `OK`. A simulação de um pedal não modifica o odômetro. Os snapshots TSV são versionados e validados na importação. A biblioteca recusa controles ISO e caracteres Unicode incompletos para evitar conteúdo de controle ou substituição silenciosa ao gravar em UTF-8. A fábrica `create` remove espaços externos de ID e nome; a importação de snapshots preserva exatamente os campos válidos armazenados, inclusive em estados construídos diretamente.

## Testes

```sh
kotlinc Main.kt -include-runtime -d app.jar
java -jar app.jar --self-test
bash tests/cli.sh app.jar
kotlinc BikeCare.kt BikeCareTests.kt -include-runtime -d bike-tests.jar
java -jar bike-tests.jar
```

O GitHub Actions compila e executa a interface original e a suíte da biblioteca, e verifica novamente em pacote fonte extraído. A suíte da CLI usa também Python 3 para criar dados sintéticos nos limites de tamanho. Os testes incluem validações, overflow, imutabilidade, histórico, manutenção, simulação e persistência.

## Pacote fonte local — 0.1.0

Na raiz, use Python 3 para gerar duas cópias idênticas do pacote e executar
as suítes após extração isolada (requer Bash, JDK 17+, Kotlin 2.1.0,
`cmp`, `sha256sum` e Python 3):

```sh
python3 scripts/package_source.py
bash scripts/verify_package.sh
```

O ZIP contém apenas os fontes, exemplos fictícios, documentação e testes;
não há JAR, runtime embutido ou dados pessoais. A criação é exclusiva (modo
0600 ou mais restrito em POSIX) e fontes com links simbólicos ou múltiplos
links físicos são recusadas. Cada arquivo fonte é limitado a 2 MiB, tanto
pelo tamanho inicial quanto pelos bytes efetivamente lidos. Alterações detectáveis da origem ou de sua identidade durante a coleta interrompem a criação; antes de criar o ZIP, a ferramenta reconfere todos os membros já coletados; o conteúdo coletado de VERSION deve corresponder à versão do pacote. Não é um snapshot atômico. Uma falha de
geração tenta remover somente o ZIP parcial criado nesta execução, sem
remover um destino preexistente ou substituído detectável. A limpeza não
é atômica contra edições externas; preserve diretórios confiáveis. O verificador reconstrói o ZIP extraído e compara
os bytes, além de repetir os testes. Use checkout e diretório de saída
confiáveis; a proteção por ACL no Windows depende do ambiente. Consulte [o histórico](CHANGELOG.md). Para reverter, abra o
commit anterior em um checkout separado e recompile; mantenha os snapshots
originais. Nenhuma migração é necessária para os snapshots válidos.

O repositório ainda não declara licença autoral. A preparação deste pacote
é para validação técnica privada e não concede direitos de redistribuição
comercial.

## Limitações

A biblioteca ainda não tem interface gráfica, sincronização em nuvem, banco de dados ou recomendações automáticas de peças. As distâncias e intervalos são fornecidos pelo usuário. O TSV é um formato local simples, sem criptografia; não armazene dados confidenciais nele.

## Quilometragem por mês e histórico confiável

A biblioteca passou a oferecer `BikeCare.monthlyMileage(state)`, que retorna um mapa ordenado de `AAAA-MM → quilômetros` com **apenas os pedais registrados** (não inclui o odômetro acumulado antes de usar o aplicativo). O resumo textual também mostra os totais mensais. Na importação de TSV, as datas dos pedais precisam estar em ordem cronológica, evitando relatórios inconsistentes. Os testes cobrem múltiplos meses, totais e rejeição de histórico adulterado.

### Relatório histórico por intervalo de datas

A consulta somente leitura `BikeCare.historyStats(state, from, through)`
agrega os pedais e serviços registrados no período **incluindo ambas as datas**.
Ela aceita datas civis válidas em `AAAA-MM-DD` (inclusive anos bissextos);
intervalos invertidos são recusados. Por exemplo, após restaurar um snapshot
válido:

```kotlin
val fimDoAno = BikeCare.historyStats(bike, "2026-12-31", "2027-01-01")
println(fimDoAno.riddenKm)
println(fimDoAno.serviceCount)
```

O resultado `BikeHistoryStats` contém quantidade de pedais, quilômetros
registrados, maior pedal, média por pedal e número de serviços, sem incluir
nomes de componentes, notas, odômetro inicial ou alertas de manutenção
atuais. Um período sem pedais tem distância, maior pedal e média iguais a
zero; ainda pode conter serviços. A consulta valida todo o estado, não
muda o histórico nem altera o formato TSV; a CLI estática de previsão
continua independente da biblioteca.

## Roteiro de qualidade

Consulte o [guia de validação e manutenção](docs/GUIA_DE_VALIDACAO.md) para reproduzir testes, entender as limitações e revisar mudanças com segurança.

A importação e a exportação de snapshots TSV usam o mesmo limite de 1.000.000 de bytes em UTF-8, incluindo as quebras de linha. Se o histórico não couber, a exportação informa o erro sem truncar registros. A importação também rejeita linhas em branco dentro do arquivo. O encerramento normal com uma quebra de linha permanece válido. Assim, registros adulterados ou excessivamente grandes não passam silenciosamente pela restauração do histórico de manutenção.

Após registrar o primeiro pedal, o odômetro de um snapshot precisa coincidir
com o do último pedal. A importação e a exportação rejeitam divergências em
vez de ajustar quilômetros. Um snapshot sem pedais preserva o odômetro inicial.
Veja a [regra de continuidade](docs/SPEC-CONSISTENCIA-SNAPSHOT.md).

## Código e roteiro de estudo

Como você calcula a quilometragem desde a instalação de um componente quando existem pedais antes dessa data? O [guia de engenharia reversa](docs/ENGENHARIA_REVERSA.md) reúne o mapa dos módulos e uma pergunta técnica baseada no projeto.

Mantido por [João Junior](https://github.com/juniordev830).
