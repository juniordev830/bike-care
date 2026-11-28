# Engenharia reversa e estudo — Bike Care

## Objetivo e fluxo

Quilometragem de bicicleta e revisão de componentes. BikeCare.kt concentra o histórico de pedais, componentes e serviços. Compare com o uso de Main.kt e os casos em BikeCareTests.kt.

**Tecnologias identificadas** · Kotlin.

**Revisão de referência** · `387d98f6cb0e`.

## Mapa do código

| Caminho | Papel de leitura | Símbolos selecionados |
| --- | --- | --- |
| [BikeCare.kt](../BikeCare.kt) | Implementação | `parseRow`, `find`, `checkDate`, `checkText`, `checkOptionalText` |
| [BikeCareTests.kt](../BikeCareTests.kt) | Implementação | `assertEquals`, `fails`, `sample` |
| [Main.kt](../Main.kt) | Implementação | — |

## Configuração e referências

Referências existentes: [ARQUITETURA.md](../ARQUITETURA.md), [docs/GUIA_DE_VALIDACAO.md](GUIA_DE_VALIDACAO.md).

## Roteiro de estudo e desenvolvimento

1. Comece pelo fluxo descrito acima e localize seus pontos de entrada no mapa. Acompanhe uma entrada válida até a transformação ou a resposta.
2. Abra um teste relacionado ao fluxo e descreva qual regra ele protege. Compare o tratamento esperado para entradas válidas, inválidas e nos limites.
3. Ao adicionar uma regra, determine qual módulo controla o dado e cubra o caso nesse nível. Em seguida, confira o efeito no comando, na API ou na interface de entrada.

**Pergunta de entrevista**

Como você calcula a quilometragem desde a instalação de um componente quando existem pedais antes dessa data?

## Testes versionados

Arquivos para começar a leitura dos cenários de teste: [BikeCareTests.kt](../BikeCareTests.kt).

Os comandos e versões de runtime usados no CI ficam em [.github/workflows/ci.yml](../.github/workflows/ci.yml).

[Voltar ao README](../README.md).
