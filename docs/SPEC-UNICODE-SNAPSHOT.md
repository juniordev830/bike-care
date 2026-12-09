# Texto dos snapshots TSV sem substituição silenciosa

- A biblioteca rejeita substitutos UTF-16 isolados nos campos de texto que
  entram no snapshot, antes de criar/importar/exportar um estado inválido.
- Pares válidos, como os de emojis, e demais textos antes válidos conservam
  forma e conteúdo ao passar pelos bytes UTF-8 e voltar do snapshot.
- Não muda o formato, o limite de bytes ou a CLI de componentes. A CLI
  continua tratando bytes UTF-8 inválidos no leitor, antes de fazer previsões.
