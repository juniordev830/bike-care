# Identidade de componentes no TSV da CLI

O nome identifica o componente sem distinguir maiúsculas de minúsculas,
assim como na biblioteca. Se duas linhas tiverem a mesma identidade,
a CLI deve encerrar com status 2, indicar as duas linhas e não emitir
previsões parciais. O arquivo não é alterado.

Após corrigir uma das entradas para um componente distinto, a CLI deve
emitir as previsões normalmente, com as grafias fornecidas.

## Identidade na biblioteca

A importação de snapshots preserva espaços externos, inclusive os de nomes
válidos criados pelo construtor público de `BikeState`. A busca para registrar
serviços ou remover componentes tenta a identidade completa primeiro (sem
distinguir maiúsculas de minúsculas). Se não encontrar, pode retirar os
espaços externos da consulta para buscar um nome comum, sem espaços na grafia
armazenada. Caso mais de um nome armazenado corresponda após esse ajuste, a
operação é recusada e pede a grafia armazenada. A regra evita registro ou
remoção de um componente diferente em snapshots que têm `Corrente` e
` Corrente `, e permite recuperar componentes com espaços externos sem
reescrever o histórico nem alterar o formato.
