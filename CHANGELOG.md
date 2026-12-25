# Histórico de versões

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
