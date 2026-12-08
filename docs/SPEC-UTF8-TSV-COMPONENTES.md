# Codificação do TSV de componentes

A interface original lê UTF-8 e não deve substituir bytes inválidos por caracteres diferentes no nome do componente.

- Aceitar nomes em UTF-8 válido e BOM inicial, mantendo os nomes e os resultados de previsão.
- Recusar UTF-8 malformado com código 2 e mensagem clara em stderr, sem emitir linhas de relatório nem alterar o arquivo.
- Não mudar o formato do TSV, as validações de campos, a filtragem ou os cálculos.
