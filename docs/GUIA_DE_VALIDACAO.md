# Desenvolvimento e validação — Bike Care

## Estado implementado

Núcleo Kotlin de histórico de pedais e manutenção de componentes, com serialização TSV local.

## Estrutura relevante

`BikeCare.kt`, `BikeCareTests.kt`, `Main.kt` e `ARQUITETURA.md`.

## Como reproduzir verificações

`kotlinc Main.kt -include-runtime -d app.jar` e `java -jar app.jar --self-test`; compilar e executar também `BikeCareTests.kt` conforme README.

Os exemplos devem usar entradas fictícias. Registrar explicitamente o que foi de fato executado no ambiente e comparar com o CI.

## Regressão prioritária

Testar intervalos por quilometragem, manutenção retroativa, prévia de pedal sem mutação, importação TSV adulterada e totais por mês. Verificar a busca de componentes com espaços externos em snapshots importados: deve selecionar a grafia armazenada, recusar ajuste de espaços ambíguo e preservar a consulta de nomes comuns.
Busca com controles antes/depois do nome deve falhar sem modificar estado.
Nos sete campos numéricos dos snapshots, testar valores ausentes, texto
fictício com controles e overflow: cada exceção deve identificar a linha e o
campo sem repetir o valor nem encadear a exceção original. Datas impossíveis
também devem ser recusadas sem expor a data rejeitada.
Para `historyStats`, verifique inclusão das datas-limite, virada de ano,
dia bissexto, intervalos inválidos/invertidos, período vazio, período só
com serviços, exclusão do odômetro inicial e preservação do snapshot.

## Próximos limites a resolver

TSV não é armazenamento seguro nem sincronizado; próxima etapa: camada de persistência com migração e backup antes de criar app móvel.

## Revisão de contribuição

- [ ] Mudança melhora uma regra, teste ou integração real.
- [ ] Cenários de entrada, saída e erro estão documentados.
- [ ] Em Linux, a CLI com destino de saída simulado cheio deve falhar com código 2 nos formatos texto, TSV, resumo JSON, validação e autoteste.
- [ ] Nada de dados pessoais, credenciais ou arquivos gerados versionados.
- [ ] PR separado antes de alterar a principal.

## Medição de referência — 25/12/2026

Linux, Kotlin 2.1.0, JDK Temurin 17.0.21.1. Cada execução iniciou uma JVM e
processou o TSV fictício pela CLI com `--resumo`. Foram feitas quatro
execuções por tamanho, descartando a primeira e usando a mediana das três
restantes. O tempo inclui inicialização, leitura, validação, ordenação e
saída JSON, não apenas o algoritmo.

| Componentes | Bytes de entrada | Mediana (ms) |
|---:|---:|---:|
| 10 | 145 | 70,933 |
| 1.000 | 14.817 | 77,660 |
| 10.000 | 167.818 | 120,043 |

A leitura é limitada a 1.000.000 de bytes, tanto para arquivo quanto para
entrada padrão; a ordenação custa O(n log n) para n componentes. As
medições são locais e não definem um SLA nem validam desempenho em Android.
Os testes exercitam 999.999, 1.000.000 e 1.000.001 bytes, controles ISO,
UTF-8, arquivos inexistentes, diretórios, links finais e FIFO em POSIX,
e recuperação exata de campos de snapshots válidos. A verificação do tipo
não é atômica com a abertura; caminhos ancestrais devem ser confiáveis. Recomenda-se
preservar o TSV original para recuperação se a validação rejeitar o arquivo.

## Verificação do pacote fonte

`bash scripts/verify_package.sh` cria duas cópias do ZIP, compara bytes,
testa a integridade, extrai em diretório temporário, reconstrói o mesmo ZIP e
recompila/testa as duas interfaces. `python3 tests/test_package.py` confirma
criação exclusiva com permissões POSIX privadas e recusa de fontes com links
físicos ou simbólicos usando somente conteúdo fictício; o verificador repete
esses testes no pacote extraído. As checagens não isolam caminhos hostis ou
alterações concorrentes. As ACLs do Windows dependem do ambiente. Não envia
arquivos a nenhum serviço externo.

No empacotamento, confira a recusa de fontes acima de 2 MiB, inclusive
quando o tamanho inicial está desatualizado. A leitura compara identidade, quantidade de links, tamanho e metadados antes/depois e caminho atual. Teste alteração concorrente, substituição de caminho e VERSION incompatível: nenhum ZIP deve ser publicado. A detecção não constitui snapshot atômico. Falhas simuladas de escrita
devem limpar a saída parcial, preservando um destino preexistente ou
substituído detectável. Use apenas diretórios privados e confiáveis.

- Para o resumo da biblioteca, importar snapshots fictícios contendo controles
  de direção e separadores Unicode em ID, nome e componente. O resumo deve
  exibi-los como sequências visíveis, preservando a grafia de letras RTL, emojis
  e os bytes originais do snapshot após reexportação.

A agenda `--agenda-km` deve agrupar saldos iguais, ordenar os grupos
numericamente e reconciliar a soma das contagens com `total`. Confira
saldos negativos, zero, positivos, seleção vazia, limite de 64 bits,
filtros e simulação. Um registro inválido fora do filtro deve impedir
qualquer saída; os bytes da entrada permanecem inalterados. A agenda
não estima segurança mecânica ou frequência ideal de revisão.
