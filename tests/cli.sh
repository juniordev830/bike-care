#!/usr/bin/env bash
set -euo pipefail

jar=${1:-app.jar}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
fixture=$tmp/componentes.tsv
printf 'componente\tultima_km\tintervalo_km\nFreio\t1000\t250\nCorrente\t0\t1000\nPneu\t1100\t500\nCabo\t1000\t200\n' > "$fixture"

printf 'Corrente\tprevisto=1000 km\tsaldo=-200 km\nCabo\tprevisto=1200 km\tsaldo=0 km\nFreio\tprevisto=1250 km\tsaldo=50 km\nPneu\tprevisto=1600 km\tsaldo=400 km\n' > "$tmp/todos"
head -n 3 "$tmp/todos" > "$tmp/ate50"
head -n 2 "$tmp/todos" > "$tmp/ate0"

java -jar "$jar" 1200 "$fixture" > "$tmp/saida"
diff -u "$tmp/todos" "$tmp/saida"
java -jar "$jar" 1200 "$fixture" --ate-km 50 > "$tmp/saida"
diff -u "$tmp/ate50" "$tmp/saida"
java -jar "$jar" 1200 "$fixture" --ate-km 0 > "$tmp/saida"
diff -u "$tmp/ate0" "$tmp/saida"
java -jar "$jar" 1100 "$fixture" --ate-km 0 > "$tmp/saida"
head -n 1 "$tmp/saida" | grep -Fx $'Corrente\tprevisto=1000 km\tsaldo=-100 km' >/dev/null
[[ $(wc -l < "$tmp/saida") == 1 ]]
printf 'componente\tultima_km\tintervalo_km\nPneu\t0\t100\n' > "$tmp/sem-pendencias.tsv"
java -jar "$jar" 0 "$tmp/sem-pendencias.tsv" --ate-km 0 > "$tmp/saida"
[[ ! -s "$tmp/saida" ]]

expect_error() {
    local expected=$1 status=0
    shift
    java -jar "$jar" "$@" > "$tmp/saida" 2> "$tmp/erro" || status=$?
    [[ $status == 2 && ! -s "$tmp/saida" ]]
    grep -F "$expected" "$tmp/erro" >/dev/null
}

# Compare current and projected status counts without revealing component names.
cp "$fixture" "$tmp/compare-original.tsv"
java -jar "$jar" 1200 "$fixture" --simular-pedal 50 --comparar-pedal > "$tmp/saida"
grep -Fx '{"total":4,"atual":{"vencidos":1,"previstos_agora":1,"futuros":2},"projetado":{"vencidos":2,"previstos_agora":1,"futuros":1},"novos_no_limite_ou_vencidos":1,"novos_vencidos":1}' "$tmp/saida" >/dev/null
java -jar "$jar" 1200 - --simular-pedal 51 --comparar-pedal < "$fixture" > "$tmp/saida"
grep -Fx '{"total":4,"atual":{"vencidos":1,"previstos_agora":1,"futuros":2},"projetado":{"vencidos":3,"previstos_agora":0,"futuros":1},"novos_no_limite_ou_vencidos":1,"novos_vencidos":2}' "$tmp/saida" >/dev/null
cmp "$fixture" "$tmp/compare-original.tsv"
printf 'componente\tultima_km\tintervalo_km\n' > "$tmp/empty-compare.tsv"
java -jar "$jar" 0 "$tmp/empty-compare.tsv" --simular-pedal 1 --comparar-pedal > "$tmp/saida"
grep -Fx '{"total":0,"atual":{"vencidos":0,"previstos_agora":0,"futuros":0},"projetado":{"vencidos":0,"previstos_agora":0,"futuros":0},"novos_no_limite_ou_vencidos":0,"novos_vencidos":0}' "$tmp/saida" >/dev/null
expect_error 'Uso:' 1200 "$fixture" --comparar-pedal
for option in --validar --resumo --tsv --somente-vencidos --comparar-pedal; do
    expect_error 'Uso:' 1200 "$fixture" --simular-pedal 50 --comparar-pedal "$option"
done
expect_error 'Uso:' 1200 "$fixture" --simular-pedal 50 --comparar-pedal --ate-km 100
expect_error 'Uso:' 1200 "$fixture" --simular-pedal 50 --comparar-pedal --componente Freio
printf 'componente\tultima_km\tintervalo_km\nFictício\t1201\t10\n' > "$tmp/compare-invalid.tsv"
expect_error 'ultima_km deve estar entre 0 e 1200' 1200 "$tmp/compare-invalid.tsv" --simular-pedal 50 --comparar-pedal
# Project 50 km without changing the source or accepting today's invalid odometer.
cp "$fixture" "$tmp/antes-simulacao.tsv"
java -jar "$jar" 1200 "$fixture" --simular-pedal 50 --resumo > "$tmp/saida"
grep -Fx '{"total":4,"vencidos":2,"previstos_agora":1,"futuros":1}' "$tmp/saida" >/dev/null
java -jar "$jar" 1200 - --simular-pedal 50 --somente-no-limite --tsv < "$fixture" > "$tmp/saida"
printf 'componente\tprevisto_km\tsaldo_km\nFreio\t1250\t0\n' > "$tmp/esperado"
diff -u "$tmp/esperado" "$tmp/saida"
java -jar "$jar" 1200 "$fixture" --simular-pedal 1000 --componente Pneu --tsv > "$tmp/saida"
grep -Fx $'Pneu\t1600\t-600' "$tmp/saida" >/dev/null
java -jar "$jar" 1200 "$fixture" --simular-pedal 1 --ate-km 49 --somente-futuros --tsv > "$tmp/saida"
grep -Fx $'Freio\t1250\t49' "$tmp/saida" >/dev/null
cmp "$fixture" "$tmp/antes-simulacao.tsv"
for distancia in 0 -1 1001 abc 9223372036854775808; do
    expect_error 'Distância de simulação inválida' 1200 "$fixture" --simular-pedal "$distancia"
done
expect_error 'Uso:' 1200 "$fixture" --simular-pedal
expect_error 'Uso:' 1200 "$fixture" --simular-pedal 1 --simular-pedal 2
expect_error 'Uso:' 1200 "$fixture" --simular-pedal 1 --validar
expect_error 'Quilometragem projetada excede' 9223372036854775807 "$fixture" --simular-pedal 1
printf 'componente\tultima_km\tintervalo_km\nFictício\t1201\t100\n' > "$tmp/futuro-invalido.tsv"
expect_error 'ultima_km deve estar entre 0 e 1200' 1200 "$tmp/futuro-invalido.tsv" --simular-pedal 50 --resumo

# A blank name is diagnosed at its physical line before any filtered output.
printf 'componente\tultima_km\tintervalo_km\nFreio\t1000\t250\n\n \t1000\t200\n' > "$tmp/nome-vazio.tsv"
expect_error 'Linha 4: componente não pode estar vazio' 1200 "$tmp/nome-vazio.tsv" --somente-vencidos --tsv

expect_error 'Limite em km inválido' 1200 "$fixture" --ate-km -1
expect_error 'Limite em km inválido' 1200 "$fixture" --ate-km 9223372036854775808
expect_error 'Limite em km inválido' 1200 "$fixture" --ate-km abc
expect_error 'Uso:' 1200 "$fixture" --ate-km
expect_error 'Uso:' 1200 "$fixture" --outra-opcao 50
# Structured export keeps integer columns, sorting, and the selected filter.
printf 'componente\tprevisto_km\tsaldo_km\nCorrente\t1000\t-200\nCabo\t1200\t0\nFreio\t1250\t50\nPneu\t1600\t400\n' > "$tmp/relatorio.tsv"
java -jar "$jar" 1200 "$fixture" --tsv > "$tmp/saida"
diff -u "$tmp/relatorio.tsv" "$tmp/saida"
head -n 3 "$tmp/relatorio.tsv" > "$tmp/filtrado.tsv"
for ordem in antes depois; do
    if [[ $ordem == antes ]]; then
        java -jar "$jar" 1200 "$fixture" --tsv --ate-km 0 > "$tmp/saida"
    else
        java -jar "$jar" 1200 "$fixture" --ate-km 0 --tsv > "$tmp/saida"
    fi
    diff -u "$tmp/filtrado.tsv" "$tmp/saida"
done
java -jar "$jar" 0 "$tmp/sem-pendencias.tsv" --tsv --ate-km 0 > "$tmp/saida"
head -n 1 "$tmp/relatorio.tsv" > "$tmp/cabecalho.tsv"
diff -u "$tmp/cabecalho.tsv" "$tmp/saida"
# Strictly overdue omits the component due at the current odometer.
head -n 1 "$tmp/todos" > "$tmp/vencidos"
java -jar "$jar" 1200 "$fixture" --somente-vencidos > "$tmp/saida"
diff -u "$tmp/vencidos" "$tmp/saida"
head -n 2 "$tmp/relatorio.tsv" > "$tmp/vencidos.tsv"
java -jar "$jar" 1200 "$fixture" --tsv --somente-vencidos --ate-km 50 > "$tmp/saida"
diff -u "$tmp/vencidos.tsv" "$tmp/saida"
java -jar "$jar" 100 "$tmp/sem-pendencias.tsv" --somente-vencidos --tsv > "$tmp/saida"
diff -u "$tmp/cabecalho.tsv" "$tmp/saida"
expect_error 'Uso:' 1200 "$fixture" --somente-vencidos --somente-vencidos

# Literal component names must not become formulas when imported.
printf 'componente\tultima_km\tintervalo_km\n=nome\t0\t20\n  +nome\t0\t10\n' > "$tmp/literal.tsv"
java -jar "$jar" 0 "$tmp/literal.tsv" --tsv > "$tmp/saida"
printf "componente\tprevisto_km\tsaldo_km\n'  +nome\t10\t10\n'=nome\t20\t20\n" > "$tmp/literal-esperado.tsv"
diff -u "$tmp/literal-esperado.tsv" "$tmp/saida"

expect_error 'Uso:' 1200 "$fixture" --tsv --tsv
expect_error 'Uso:' 1200 "$fixture" --ate-km 0 --ate-km 50
expect_error 'Uso:' 1200 "$fixture" --tsv --ate-km

printf 'Linha inválida\n' >> "$fixture"
expect_error 'Esperadas 3 colunas' 1200 "$fixture" --ate-km 0
expect_error 'Esperadas 3 colunas' 1200 "$fixture" --tsv
expect_error 'Esperadas 3 colunas' 1200 "$fixture" --somente-vencidos --tsv

printf '\xEF\xBB\xBFcomponente\tultima_km\tintervalo_km\nItem A\t0\t100\n\nItem B\t20\n' > "$tmp/coluna-ausente.tsv"
expect_error 'Linha 4: Esperadas 3 colunas' 1200 "$tmp/coluna-ausente.tsv" --ate-km 0
printf 'componente\tultima_km\tintervalo_km\n\nItem A\ttexto\t100\n' > "$tmp/numero-invalido.tsv"
expect_error 'Linha 3: ultima_km deve ser um inteiro' 1200 "$tmp/numero-invalido.tsv"
printf 'componente\tultima_km\tintervalo_km\nItem A\t20\t9223372036854775808\n' > "$tmp/numero-grande.tsv"
expect_error 'Linha 2: intervalo_km deve ser um inteiro' 1200 "$tmp/numero-grande.tsv"

printf '\xEF\xBB\xBFcomponente\tultima_km\tintervalo_km\n\nItem A\t0\t100\n' > "$tmp/bom-valido.tsv"
java -jar "$jar" 0 "$tmp/bom-valido.tsv" > "$tmp/saida"
grep -Fx $'Item A\tprevisto=100 km\tsaldo=100 km' "$tmp/saida" >/dev/null

printf '\xEF\xBB\xBFcomponente\tultima_km\tintervalo_km\nPeça fictícia\t0\t100\n' > "$tmp/utf8-valido.tsv"
java -jar "$jar" 0 "$tmp/utf8-valido.tsv" > "$tmp/saida"
grep -Fx $'Peça fictícia\tprevisto=100 km\tsaldo=100 km' "$tmp/saida" >/dev/null

printf 'componente\tultima_km\tintervalo_km\nPeça A\t0\t100\nPeça \xC3\t0\t100\n' > "$tmp/utf8-invalido.tsv"
cp "$tmp/utf8-invalido.tsv" "$tmp/utf8-copia.tsv"
expect_error 'O TSV deve estar codificado em UTF-8 válido' 0 "$tmp/utf8-invalido.tsv"
cmp "$tmp/utf8-invalido.tsv" "$tmp/utf8-copia.tsv"

printf 'componente\tultima_km\tintervalo_km\nPeça A\t0\t100\n\nPEÇA A\t0\t200\n' > "$tmp/duplicado.tsv"
cp "$tmp/duplicado.tsv" "$tmp/duplicado-original.tsv"
expect_error 'Linha 4: Componente repetido (primeira ocorrência na linha 2)' 0 "$tmp/duplicado.tsv"
cmp "$tmp/duplicado.tsv" "$tmp/duplicado-original.tsv"

printf 'componente\tultima_km\tintervalo_km\nPeça A\t0\t100\n\nPeça B\t0\t200\n' > "$tmp/duplicado.tsv"
java -jar "$jar" 0 "$tmp/duplicado.tsv" > "$tmp/saida"
printf 'Peça A\tprevisto=100 km\tsaldo=100 km\nPeça B\tprevisto=200 km\tsaldo=200 km\n' > "$tmp/esperado"
diff -u "$tmp/esperado" "$tmp/saida"

# Rules must not change with the JVM locale (Turkish I/i is a useful boundary).
printf 'componente\tultima_km\tintervalo_km\nItem A\t0\t100\nitem a\t0\t200\n' > "$tmp/locale.tsv"
status=0
java -Duser.language=tr -Duser.country=TR -jar "$jar" 0 "$tmp/locale.tsv" > "$tmp/saida" 2> "$tmp/erro" || status=$?
[[ $status == 2 && ! -s "$tmp/saida" ]]
grep -F 'Linha 3: Componente repetido (primeira ocorrência na linha 2)' "$tmp/erro" >/dev/null

# Semantic errors in a later row must report its physical line and emit no partial TSV.
for variant in futuro negativo intervalo overflow; do
    case "$variant" in
        futuro) km=1200; row=$'Peça B\t1201\t20'; message='ultima_km deve estar entre 0 e 1200' ;;
        negativo) km=1200; row=$'Peça B\t-1\t20'; message='ultima_km deve estar entre 0 e 1200' ;;
        intervalo) km=1200; row=$'Peça B\t100\t0'; message='intervalo_km deve ser maior que zero' ;;
        overflow) km=9223372036854775807; row=$'Peça B\t9223372036854775807\t1'; message='intervalo_km excede a quilometragem máxima' ;;
    esac
    printf 'componente\tultima_km\tintervalo_km\nPeça A\t0\t100\n\n%s\n' "$row" > "$tmp/faixa.tsv"
    cp "$tmp/faixa.tsv" "$tmp/faixa-original.tsv"
    expect_error "Linha 4: $message" "$km" "$tmp/faixa.tsv" --ate-km 0 --tsv
    cmp "$tmp/faixa.tsv" "$tmp/faixa-original.tsv"
done

# Read-only aggregate output keeps the selected filters without exposing names.
fixture=$tmp/resumo-input.tsv
printf 'componente\tultima_km\tintervalo_km\nFreio\t1000\t250\nCorrente\t0\t1000\nPneu\t1100\t500\nCabo\t1000\t200\n' > "$fixture"
cp "$fixture" "$tmp/original.tsv"
java -jar "$jar" 1200 "$fixture" --resumo > "$tmp/saida"
grep -Fx '{"total":4,"vencidos":1,"previstos_agora":1,"futuros":2}' "$tmp/saida"
java -jar "$jar" 1200 "$fixture" --ate-km 0 --resumo > "$tmp/saida"
grep -Fx '{"total":2,"vencidos":1,"previstos_agora":1,"futuros":0}' "$tmp/saida"
java -jar "$jar" 1200 "$fixture" --resumo --somente-vencidos > "$tmp/saida"
grep -Fx '{"total":1,"vencidos":1,"previstos_agora":0,"futuros":0}' "$tmp/saida"
expect_error 'Uso:' 1200 "$fixture" --tsv --resumo
expect_error 'Uso:' 1200 "$fixture" --resumo --resumo
cmp "$fixture" "$tmp/original.tsv"

# Plan scheduled work after todays odometer without already due entries.
java -jar "$jar" 1200 "$fixture" --somente-futuros --ate-km 50 > "$tmp/saida"
grep -Fx $'Freio\tprevisto=1250 km\tsaldo=50 km' "$tmp/saida" >/dev/null
[[ $(wc -l < "$tmp/saida") == 1 ]]
java -jar "$jar" 1200 "$fixture" --somente-futuros --ate-km 0 --resumo > "$tmp/saida"
grep -Fx '{"total":0,"vencidos":0,"previstos_agora":0,"futuros":0}' "$tmp/saida" >/dev/null
expect_error 'Uso:' 1200 "$fixture" --somente-futuros --somente-vencidos
expect_error 'Uso:' 1200 "$fixture" --somente-vencidos --somente-futuros
expect_error 'Uso:' 1200 "$fixture" --somente-futuros --somente-futuros


java -jar "$jar" 1200 "$fixture" --somente-no-limite --ate-km 0 --resumo > "$tmp/saida"
grep -Fx '{"total":1,"vencidos":0,"previstos_agora":1,"futuros":0}' "$tmp/saida" >/dev/null
expect_error 'Uso:' 1200 "$fixture" --somente-no-limite --somente-futuros
expect_error 'Uso:' 1200 "$fixture" --somente-vencidos --somente-no-limite
expect_error 'Uso:' 1200 "$fixture" --somente-no-limite --somente-no-limite

# Standard input preserves BOM handling, ordering, and diagnostics.
java -jar "$jar" 0 "$tmp/utf8-valido.tsv" --tsv > "$tmp/esperado"
java -jar "$jar" 0 - --tsv < "$tmp/utf8-valido.tsv" > "$tmp/saida"
diff -u "$tmp/esperado" "$tmp/saida"
expect_error 'O TSV deve estar codificado em UTF-8 válido' 0 - < "$tmp/utf8-invalido.tsv"
expect_error 'Linha 4: Esperadas 3 colunas' 1200 - --resumo < "$tmp/coluna-ausente.tsv"

java -jar "$jar" 1200 "$fixture" --validar > "$tmp/saida"
grep -Fx '{"componentes":4}' "$tmp/saida" >/dev/null
java -jar "$jar" 1200 - --validar < "$fixture" > "$tmp/saida"
grep -Fx '{"componentes":4}' "$tmp/saida" >/dev/null
expect_error 'Linha 4: Esperadas 3 colunas' 1200 - --validar < "$tmp/coluna-ausente.tsv"
expect_error 'Uso:' 1200 "$fixture" --validar --resumo
expect_error 'Uso:' 1200 "$fixture" --validar --ate-km 0
# Match one complete component name, preserving status filters and full input validation.
fixture=$tmp/componente.tsv
printf 'componente\tultima_km\tintervalo_km\nCâmbio traseiro\t1000\t250\nCâmbio dianteiro\t0\t1000\n' > "$fixture"
cp "$fixture" "$tmp/componente-original.tsv"
java -jar "$jar" 1200 "$fixture" --componente 'CÂMBIO TRASEIRO' --ate-km 50 > "$tmp/saida"
printf 'Câmbio traseiro\tprevisto=1250 km\tsaldo=50 km\n' > "$tmp/esperado"
diff -u "$tmp/esperado" "$tmp/saida"
java -jar "$jar" 1200 - --componente 'Câmbio' --resumo < "$fixture" > "$tmp/saida"
grep -Fx '{"total":0,"vencidos":0,"previstos_agora":0,"futuros":0}' "$tmp/saida" >/dev/null
java -jar "$jar" 1200 "$fixture" --componente 'Câmbio traseiro' --somente-vencidos > "$tmp/saida"
[[ ! -s "$tmp/saida" ]]
expect_error 'Uso:' 1200 "$fixture" --componente
expect_error 'Uso:' 1200 "$fixture" --componente '   '
expect_error 'Uso:' 1200 "$fixture" --componente 'Câmbio' --componente 'Freio'
expect_error 'Uso:' 1200 "$fixture" --componente 'Câmbio' --validar
cmp "$fixture" "$tmp/componente-original.tsv"
printf 'Outro\t100\n' >> "$fixture"
expect_error 'Linha 4: Esperadas 3 colunas' 1200 "$fixture" --componente 'Câmbio traseiro'
# Reject terminal controls before displaying or exporting any component.
for control in $'\x1b' $'\x7f' $'\xc2\x9b'; do
    printf 'componente\tultima_km\tintervalo_km\nItem A\t0\t100\nItem%s31m\t0\t100\n' "$control" > "$tmp/control.tsv"
    expect_error 'Linha 3: componente contém caracteres de controle' 0 "$tmp/control.tsv" --tsv
done
# Unicode direction controls and line separators can disguise fields in text/TSV.
for control in $'\u061c' $'\u200e' $'\u200f' $'\u2028' $'\u2029' $'\u202a' $'\u202b' $'\u202c' $'\u202d' $'\u202e' $'\u2066' $'\u2067' $'\u2068' $'\u2069'; do
    printf 'componente\tultima_km\tintervalo_km\nItem A\t0\t100\n%s=fixture\t0\t100\n' "$control" > "$tmp/unicode-control.tsv"
    cp "$tmp/unicode-control.tsv" "$tmp/unicode-control-original.tsv"
    expect_error 'Linha 3: componente contém caracteres de controle' 0 "$tmp/unicode-control.tsv" --tsv
    expect_error 'Uso:' 0 "$tmp/utf8-valido.tsv" --componente "${control}fixture"
    cmp "$tmp/unicode-control.tsv" "$tmp/unicode-control-original.tsv"
done
# Joining characters used in scripts/emoji remain valid in ordinary names.
printf 'componente\tultima_km\tintervalo_km\nFictício 👩‍🔧\t0\t100\n' > "$tmp/joiner.tsv"
java -jar "$jar" 0 "$tmp/joiner.tsv" --tsv > "$tmp/saida"
grep -Fx $'Fictício 👩‍🔧\t100\t100' "$tmp/saida" >/dev/null
# Exact byte boundary for both file and stdin, including UTF-8 and newlines.
python3 - "$tmp" <<'PYTEST'
from pathlib import Path
import sys
directory = Path(sys.argv[1])
base = "componente\tultima_km\tintervalo_km\nPeça\t0\t100\n".encode()
for size in (999999, 1000000, 1000001):
    (directory / f"size-{size}.tsv").write_bytes(base + b" " * (size - len(base)))
PYTEST
for size in 999999 1000000; do
    java -jar "$jar" 0 "$tmp/size-$size.tsv" --validar > "$tmp/saida"
    grep -Fx '{"componentes":1}' "$tmp/saida" >/dev/null
    java -jar "$jar" 0 - --validar < "$tmp/size-$size.tsv" > "$tmp/saida"
    grep -Fx '{"componentes":1}' "$tmp/saida" >/dev/null
done
expect_error "TSV de componentes excede 1 MB" 0 "$tmp/size-1000001.tsv" --validar
expect_error "TSV de componentes excede 1 MB" 0 - --tsv < "$tmp/size-1000001.tsv"
# Verify path rejection without opening a special file or leaking its name.
python3 - "$jar" "$tmp" <<'PYTEST'
import os
from pathlib import Path
import subprocess
import sys

jar, directory = sys.argv[1:]
root = Path(directory)
regular = root / "original.tsv"
regular.write_text("componente\tultima_km\tintervalo_km\nFictício\t0\t100\n", encoding="utf-8")
original = regular.read_bytes()
paths = [root / "private-missing.tsv", root / "private-directory"]
paths[1].mkdir()
if os.name == "posix":
    alias = root / "private-link.tsv"
    alias.symlink_to(regular)
    paths.append(alias)
    parent = root / "private-linked-parent"
    parent.symlink_to(root, target_is_directory=True)
    paths.extend([parent / regular.name, parent / ".." / root.name / regular.name])
    directory = root / "real-directory"
    directory.mkdir()
    result = subprocess.run(["java", "-jar", jar, "0", str(directory / ".." / regular.name), "--validar"],
                            capture_output=True, text=True, timeout=5)
    assert result.returncode == 0 and result.stdout.strip() == '{"componentes":1}', result
    fifo = root / "private-pipe.tsv"
    os.mkfifo(fifo)
    paths.append(fifo)
for path in paths:
    for mode in ("--validar", "--resumo", "--tsv"):
        result = subprocess.run(["java", "-jar", jar, "0", str(path), mode],
                                capture_output=True, text=True, timeout=5)
        assert result.returncode == 2 and not result.stdout, result
        assert "arquivo regular" in result.stderr, result
        assert str(root) not in result.stderr and path.name not in result.stderr, result
        assert regular.read_bytes() == original
PYTEST
# Failed report writes must never be reported as successful (Linux simulation).
if [[ -c /dev/full ]]; then
    for modo in texto --tsv --resumo --validar --agenda-km --self-test; do
        status=0
        if [[ $modo == --self-test ]]; then
            java -jar "$jar" --self-test > /dev/full 2> "$tmp/erro" || status=$?
        elif [[ $modo == texto ]]; then
            java -jar "$jar" 0 "$tmp/utf8-valido.tsv" > /dev/full 2> "$tmp/erro" || status=$?
        else
            java -jar "$jar" 0 "$tmp/utf8-valido.tsv" "$modo" > /dev/full 2> "$tmp/erro" || status=$?
        fi
        [[ $status == 2 ]]
        grep -Fx 'Erro: Não foi possível escrever a saída' "$tmp/erro" >/dev/null
    done
fi
# Agenda agrupa prazos iguais e preserva ordenação, filtros e entrada.
printf 'componente\tultima_km\tintervalo_km\nA\t0\t100\nB\t0\t120\nC\t0\t150\nD\t100\t50\nE\t100\t100\n' > "$tmp/agenda.tsv"
cp "$tmp/agenda.tsv" "$tmp/agenda-original.tsv"
java -jar "$jar" 120 "$tmp/agenda.tsv" --agenda-km > "$tmp/saida"
grep -Fx '{"total":5,"grupos":[{"saldo_km":-20,"componentes":1},{"saldo_km":0,"componentes":1},{"saldo_km":30,"componentes":2},{"saldo_km":80,"componentes":1}]}' "$tmp/saida"
java -jar "$jar" 120 - --simular-pedal 30 --agenda-km --ate-km 0 < "$tmp/agenda.tsv" > "$tmp/saida"
grep -Fx '{"total":4,"grupos":[{"saldo_km":-50,"componentes":1},{"saldo_km":-30,"componentes":1},{"saldo_km":0,"componentes":2}]}' "$tmp/saida"
java -jar "$jar" 120 "$tmp/agenda.tsv" --agenda-km --somente-futuros --ate-km 30 > "$tmp/saida"
grep -Fx '{"total":2,"grupos":[{"saldo_km":30,"componentes":2}]}' "$tmp/saida"
java -jar "$jar" 120 "$tmp/agenda.tsv" --agenda-km --componente X > "$tmp/saida"
grep -Fx '{"total":0,"grupos":[]}' "$tmp/saida"
cmp "$tmp/agenda.tsv" "$tmp/agenda-original.tsv"
for mode in --resumo --tsv --validar --agenda-km; do
    expect_error 'Uso:' 120 "$tmp/agenda.tsv" --agenda-km "$mode"
done
expect_error 'Uso:' 120 "$tmp/agenda.tsv" --simular-pedal 3 --comparar-pedal --agenda-km
printf 'Falso\t1\n' >> "$tmp/agenda.tsv"
expect_error 'Linha 7: Esperadas 3 colunas' 120 "$tmp/agenda.tsv" --agenda-km --componente A
printf 'componente\tultima_km\tintervalo_km\nMax\t0\t9223372036854775807\n' > "$tmp/agenda-max.tsv"
java -jar "$jar" 0 "$tmp/agenda-max.tsv" --agenda-km > "$tmp/saida"
grep -Fx '{"total":1,"grupos":[{"saldo_km":9223372036854775807,"componentes":1}]}' "$tmp/saida"
echo '142 cenários CLI + verificações de caminhos e escrita OK'
