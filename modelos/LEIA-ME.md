# Modelos para importar cifras no Cantorial

Dois formatos são aceitos. Use o que for mais fácil para você.

## Texto (.txt) — `modelo-cifra.txt`

Os acordes ficam na linha de cima da letra, alinhados com a sílaba onde entram (como nos sites de cifras).
Use espaços para alinhar, não tabulação. As primeiras linhas podem trazer os dados da música:

| Linha            | Obrigatória | Exemplos aceitos                                      |
|------------------|-------------|-------------------------------------------------------|
| `Artista:`       | **sim**     | `Artista: Luiz Gonzaga` (também `Intérprete:`, `Banda:`) |
| `Título:`        | não         | `Título: Asa Branca` (também `Música:`)               |
| `Capotraste:`    | não         | `Capotraste: 2ª casa`, `Capotraste na 2ª casa`, `Capo: 2` |
| `Tom:`           | não         | `Tom: G` (sem ela, o app descobre o tom pelos acordes) |

Além do artista, basta ter **letra ou acordes**: uma letra sem acordes é aceita, e um arranjo sem letra
(seções, acordes separados por `|`, BPM) também.
Se faltar título ou artista, o app usa o nome do arquivo: `Luiz Gonzaga - Asa Branca.txt`.

## ChordPro (.cho, .chopro, .pro) — `modelo-cifra.cho`

Os acordes ficam entre colchetes, antes da sílaba onde entram. O app os coloca na linha de cima da letra.

| Diretiva             | Obrigatória | Significado                 |
|----------------------|-------------|-----------------------------|
| `{artist: ...}`      | **sim**     | Artista                     |
| `{title: ...}`       | não         | Título                      |
| `{capo: 2}`          | não         | Casa do capotraste          |
| `{key: G}`           | não         | Tom                         |
| `{tempo: 72}`        | não         | Andamento (vira "72 BPM")   |
| `{start_of_chorus}`  | não         | Início do refrão            |
| `{comment: ...}`     | não         | Linha de texto (ex.: intro) |

Vários arquivos podem ser importados de uma vez, e um mesmo arquivo ChordPro pode ter várias músicas
separadas por `{new_song}`.

## Graus

Não escreva os graus: o app calcula sozinho o grau de cada acorde no tom (ex.: no tom de G, C=4 e
D/F#=5/7) e mostra uma linha de graus abaixo dos acordes. Linhas de graus que vierem no arquivo são
descartadas na importação.
