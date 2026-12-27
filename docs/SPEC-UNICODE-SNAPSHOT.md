# Texto dos snapshots TSV sem substituição silenciosa

- A biblioteca rejeita substitutos UTF-16 isolados nos campos de texto que
  entram no snapshot, antes de criar/importar/exportar um estado inválido.
- Pares válidos, como os de emojis, e demais textos antes válidos conservam
  forma e conteúdo ao passar pelos bytes UTF-8 e voltar do snapshot.
- Não muda o formato, o limite de bytes ou a CLI de componentes. A CLI
  continua tratando bytes UTF-8 inválidos no leitor, antes de fazer previsões.

- O resumo humano da biblioteca torna visíveis controles de direção Unicode
  e separadores U+2028/U+2029 nos nomes e ID, sem reescrever snapshots legados
  nem alterar a identidade dos componentes; letras RTL e emojis válidos são preservados.

- Na restauração, os sete campos numéricos de BIKE, COMPONENT, RIDE e SERVICE
  devem ser representáveis como inteiros de 64 bits. Uma falha de conversão
  indica linha física e campo, sem reproduzir a entrada (incluindo controles
  eventualmente presentes em um campo inválido) nem anexar a exceção original.
  A validação de datas não inclui a data inválida na mensagem.
