# Arquitetura — Bike Care

## Núcleo local implementado (0.1.0)

O repositório contém duas interfaces Kotlin independentes:

| Componente | Responsabilidade |
| --- | --- |
| [Main.kt](Main.kt) | Interface de terminal, leitura e validação do TSV de componentes, cálculo e filtros da previsão, saída textual/TSV/JSON |
| [BikeCare.kt](BikeCare.kt) | Domínio imutável, cadastro e histórico de pedais/serviços, previsão e simulação, estatísticas totais/mensais/por intervalo, serialização e restauração do snapshot |
| [BikeCareTests.kt](BikeCareTests.kt) | Testes executáveis do domínio |
| [tests/cli.sh](tests/cli.sh) | Testes da interface de terminal |
| [scripts/verify_package.sh](scripts/verify_package.sh) | Reconstrução e validação de pacote fonte extraído |

A CLI lê o odômetro e os parâmetros fornecidos pelo usuário e não altera o
arquivo de componentes. Sua entrada TSV não é o formato versionado de snapshot
da biblioteca. A biblioteca valida estados, retorna cópias imutáveis nas
operações e não gerencia armazenamento, rede nem recomendações mecânicas.
A restauração identifica erros de conversão numérica por linha e campo, sem
repetir os valores do snapshot em exceções. Datas inválidas também não são
reproduzidas nos diagnósticos.
O histórico mensal e por intervalo é calculado somente sobre eventos
registrados, sem incluir quilometragem acumulada antes do cadastro. O relatório
por intervalo inclui ambas as datas e não expõe os campos livres dos registros.
O mapa no [README](README.md#como-o-bike-care-funciona-hoje) apresenta os
fluxos executáveis.

## Escopo funcional

- [x] Cadastrar bicicleta e componentes (biblioteca).
- [x] Registrar quilometragem e manutenção (biblioteca).
- [x] Listar serviços previstos (CLI e biblioteca).
- [x] Validar, exportar e restaurar snapshots em memória (biblioteca).
- [x] Consultar estatísticas de pedais e serviços por período (biblioteca).

## Arquitetura móvel proposta — não implementada

A evolução planejada é uma aplicação Android de manutenção offline com regras
separadas da interface. Kotlin, Jetpack Compose e Room fazem parte da proposta;
o pacote fonte atual não contém aplicativo Android nem estabelece prontidão
para distribuição móvel.

| Camada futura | Responsabilidade |
| --- | --- |
| Entrada e interface | Receber dados, mostrar validações e apresentar o resultado |
| Casos de uso | Coordenar operações de cadastro, consulta e histórico |
| Domínio | Reutilizar as regras, invariantes e transformações existentes |
| Adaptadores | Isolar arquivos, persistência e serviços externos quando necessários |

## Dados e validação

Não há serviços externos conectados, banco de dados ou dados reais no pacote.
Exemplos usam entradas fictícias. O snapshot não é criptografado; sua gravação
e recuperação no disco dependem da aplicação chamadora. Intervalos são
parâmetros do usuário, não recomendações de segurança mecânica.

Consulte [o guia de validação](docs/GUIA_DE_VALIDACAO.md) e os comandos
de compilação e testes no [README](README.md#testes). O CI compila/testa a CLI,
a biblioteca e o pacote extraído, mas não valida dispositivos Android.

### Comparação agregada da simulação

A CLI valida o TSV completo usando o odômetro atual, calcula os vencimentos uma vez e compara cada limite com os dois odômetros. `--simular-pedal N --comparar-pedal` emite somente JSON de contagens, sem identificar componentes nem alterar o arquivo. Não é compatível com filtros ou outros formatos.

A CLI também agrupa a previsão ordenada por saldo exato em `--agenda-km`.
A agregação ocorre após filtros e simulação, reconciliando o total sem alterar os dados de origem.
