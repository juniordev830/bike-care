# Histórico de versões

## Não publicado

- CLI: agenda agregada por saldo de manutenção, combinável com filtros e simulação, sem nomes.

- CLI: comparação agregada do estado atual e projetado da simulação, com contagens de transições de vencimento, sem nomes.

- Restauração de snapshots informa a linha e o campo de números inválidos, sem
  expor o conteúdo recebido ou a exceção de conversão original; erros de data
  não repetem o valor rejeitado.

- Empacotamento rejeita alterações detectáveis das fontes e VERSION divergente antes de criar ZIP.

- CLI verifica se a saída foi realmente escrita, devolvendo código 2 quando a gravação falha, inclusive em resumos e validação.

- CLI recusa controles Unicode de direção e separadores de linha/parágrafo nos nomes e filtros de componentes, antes de gerar qualquer saída.

- Empacotamento limita cada fonte a 2 MiB e tenta limpar apenas a saída
  parcial criada por uma geração que falhou.

- Biblioteca: estatísticas do histórico por intervalo de datas inclusivo,
  sem expor notas ou nomes de componentes.
- Busca de componentes valida controles e Unicode antes de ajustar espaços;
  consultas inválidas não selecionam peças e diagnósticos não reproduzem
  nomes desconhecidos.


- A CLI recusa arquivos de entrada não regulares e links simbólicos finais
  antes de abrir; erros de leitura não expõem caminhos.

- Busca exata de componentes em snapshots com espaços externos antes do
  ajuste por conveniência; recusa ajustes ambíguos.
- Pacote fonte privado com criação exclusiva, recusa de links físicos e
  teste de reconstrução pela extração.

## 0.1.0 — núcleo local

- Limita a leitura do cadastro de componentes a 1.000.000 de bytes, tanto
  para arquivo quanto para entrada padrão, antes de decodificar UTF-8.
- Rejeita caracteres de controle nos nomes de componentes da CLI e nos
  campos textuais da biblioteca, sem mostrar registros parcialmente.
- Restaura ID e nome do snapshot exatamente como armazenados, inclusive
  espaços externos válidos de estados construídos diretamente.
- Oferece pacote fonte reproduzível e testes após extração independente.

Interface de terminal e biblioteca Kotlin separadas. A proposta de app
Android não é implementada; o pacote não contém executáveis nem runtime.
