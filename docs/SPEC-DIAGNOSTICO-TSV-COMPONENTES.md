# Diagnóstico do TSV de componentes

A interface original deve apontar onde está um erro de estrutura ou de número para facilitar a correção da planilha local.

## Critérios de aceitação

- Erro de quantidade de colunas identifica a linha física, contando cabeçalho e linhas em branco.
- Valor que não cabe em um inteiro de 64 bits em `ultima_km` ou `intervalo_km` identifica a linha e a coluna, sem repetir a célula.
- O cabeçalho com BOM, as linhas em branco e a ordenação de arquivos válidos continuam funcionando. A CLI valida o TSV inteiro antes de emitir linhas e retorna código 2 sem stdout em caso de erro.
