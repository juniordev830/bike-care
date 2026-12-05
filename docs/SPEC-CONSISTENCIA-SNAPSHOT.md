# Continuidade do odômetro nos snapshots

Um TSV com pedais deve registrar no cabeçalho o mesmo odômetro do
último pedal. Uma divergência indica distância sem histórico; aceitar
esse arquivo permite restaurar um estado no qual não se consegue
registrar o próximo pedal.

- Importação e exportação sinalizam a divergência, sem corrigir ou
  descartar quilômetros automaticamente.
- Um estado sem pedais mantém o odômetro inicial informado. A primeira
  atividade pode partir desse valor.
- Um TSV consistente mantém o formato v1 e permite continuar o histórico
  depois da restauração. A CLI de manutenção e as simulações em memória
  mantêm o comportamento atual.
