# Identidade de componentes no TSV da CLI

O nome identifica o componente sem distinguir maiúsculas de minúsculas,
assim como na biblioteca. Se duas linhas tiverem a mesma identidade,
a CLI deve encerrar com status 2, indicar as duas linhas e não emitir
previsões parciais. O arquivo não é alterado.

Após corrigir uma das entradas para um componente distinto, a CLI deve
emitir as previsões normalmente, com as grafias fornecidas.
