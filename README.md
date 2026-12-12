<div align="center">

# 🔗 Joinable Table Search con MergeList

**Homework 5 — Ingegneria dei Dati (Università Roma Tre)**

Gruppo: **Alessio Pecilli · Matteo Cerretani · Alessio Natale Scarpa**

Implementazione in **Java 21** dell'algoritmo **MergeList** per la *top-k overlap set similarity search*
su **Apache Lucene 10**, valutata sulle **550.271 tabelle** del dataset `tables` del progetto Mentor.

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Lucene](https://img.shields.io/badge/Apache%20Lucene-10.3-blue?logo=apache)
![Tests](https://img.shields.io/badge/tests-122%20passed-brightgreen)
![Coverage](https://img.shields.io/badge/coverage-100%25%20lines%20%7C%20100%25%20branches-brightgreen)
![Build](https://img.shields.io/badge/build-maven-C71A36?logo=apachemaven)

</div>

---

## Indice

1. [Il problema](#-il-problema)
2. [L'algoritmo MergeList](#-lalgoritmo-mergelist)
3. [Architettura](#-architettura)
4. [Quick start](#-quick-start)
5. [Riuso in altri progetti](#-riuso-in-altri-progetti)
6. [Il dataset `tables`](#-il-dataset-tables)
7. [Valutazione sperimentale](#-valutazione-sperimentale)
8. [Test e qualità](#-test-e-qualità)
9. [Sfide affrontate](#-sfide-affrontate)
10. [Struttura del repository](#-struttura-del-repository)

---

## 🎯 Il problema

Data una colonna **Q** (la *query*) e un insieme Ω di colonne di un data lake, trovare le **k colonne
X ∈ Ω con overlap |Q ∩ X| massimo**: sono le colonne con cui Q è più *joinabile* (equi-join sui valori).

L'overlap — a differenza della Jaccard — non penalizza colonne grandi: se due colonne condividono gli
stessi 3 valori con Q, il numero di tuple che il join produce è lo stesso indipendentemente da |X|.

```
Q = {Roma, La Spezia, Milano, Vienna}          top-k per |Q ∩ X|
```

## ⚙️ L'algoritmo MergeList

**Indicizzazione** — per ogni valore (token) si costruisce la *posting list* delle colonne che lo
contengono: l'insieme delle posting list è l'**indice invertito** *valore → colonne*.

**Interrogazione**

1. inizializza la mappa `set2count` (colonna → token in comune);
2. per ogni token di Q consulta il **dizionario**: se il token esiste, **leggi l'intera posting list**
   e incrementa il contatore di ogni colonna candidata;
3. ordina i candidati per contatore e restituisci i primi k.

**Costo**: Σ<sub>x ∈ Q ∩ U</sub> L(f<sub>x</sub>) — la somma delle lunghezze delle posting list lette,
più l'ordinamento dei candidati (qui con un heap di dimensione k, O(n log k)).

### Come è mappato su Lucene

| Concetto di MergeList | Struttura Lucene |
|---|---|
| set X (colonna) | un `Document` (id `tableId#indice`, header, contesto, \|X\|) |
| token x | un termine non analizzato del campo `values` (`IndexOptions.DOCS`: solo docId) |
| dizionario U | il *terms dictionary* del campo (`TermsEnum.seekExact`) |
| posting list di x | `PostingsEnum` del termine, letta per intero |
| `set2count` | `HashMap<docId, contatore>` (rispettando i documenti cancellati) |

Il cuore è in [`MergeListSearcher`](src/main/java/it/uniroma3/idd/jts/search/MergeListSearcher.java) e nella sua variante esatta con pruning [`MergeOptSearcher`](src/main/java/it/uniroma3/idd/jts/search/MergeOptSearcher.java).
Per confronto sono implementati anche:

- **`MergeOptSearcher`** — ordina i token per `docFreq` crescente e, appena la soglia `tau` del `k`-esimo candidato supera le liste rimanenti (`tau > rem`), passa alla fase di verifica saltando sulle posting list Zipf lunghe con `PostingsEnum.advance(int)` (risultati **identici al 100%**);
- **`LuceneQuerySearcher`** — baseline: `BooleanQuery` con una clausola `SHOULD ConstantScoreQuery(values:x)`
  per token, così lo score di Lucene è esattamente |Q ∩ X|;
- **`BruteForceSearcher`** — ground truth in memoria, confronta Q con *ogni* colonna.

A parità di overlap, con tie-breaker di default (`DOC_ID`), tutti ordinano per docId crescente e i risultati coincidono **identici**. Con `--tie-break size` (`TieBreaker.SMALLEST_COLUMN`) e `--same-type` (`ColumnType`) è inoltre possibile massimizzare la Jaccard e filtrare i falsi positivi cross-tipo.

## 🏗️ Architettura

```
            ┌───────────────┐   ┌────────────────┐   ┌─────────────────────┐
 dataset ──▶│  TableSource  │──▶│ ValueNormalizer│──▶│  ColumnIndexWriter  │──▶  indice Lucene
 (JSON/CSV) │ (pluggabile)  │   │ (pluggabile)   │   │ upsert / delete     │     valore → colonne
            └───────────────┘   └────────────────┘   └─────────────────────┘
                                                                │
   query (valori / colonna / CSV) ──▶ JoinableTableSearch ──▶ JoinSearcher ──▶ top-k JoinResult
                                       (facciata)             ├─ MergeListSearcher
                                                              ├─ MergeOptSearcher
                                                              ├─ LuceneQuerySearcher
                                                              └─ BruteForceSearcher
```

| Package | Contenuto |
|---|---|
| `model` | `Table`, `Column` (valori grezzi + estrazione dei token), `ColumnType` (`NUMERIC`, `DATE`, `TEXT`, `EMPTY`) |
| `io` | `TableSource` (interfaccia), `WikiTablesJsonSource` (formato Mentor, anche `.gz`/`.tar.gz`), `CsvTableSource` (CSV/TSV, file o cartella) |
| `normalize` | `ValueNormalizer` (interfaccia funzionale), `Normalizers` (`standard`, `enhanced`, `lowercase`, `exact`) |
| `index` | `ColumnIndexWriter`, `ParallelIndexer` (indicizzazione parallela a memoria costante), `IndexFields` |
| `search` | `JoinSearcher`, `MergeListSearcher`, `MergeOptSearcher`, `LuceneQuerySearcher`, `BruteForceSearcher`, `Set2Count`, `TopK`, `TieBreaker`, `ColumnSizes`, `ColumnTypes`, `JoinResult`, `SearchResult` |
| `stats` | `DatasetStatistics`, `IndexStatistics`, `Histogram` |
| `eval` | `QuerySampler`, `Experiments` (correttezza, efficienza, efficacia, ablation study), `EvaluationSuite` |
| `web` | `SearchApiService`, `JtsHttpServer` (API REST live su Lucene in RAM + serving statico del frontend) |
| `cli` | `Main` (comandi `stats`, `index`, `index-stats`, `search`, `eval`, `demo`, `serve`) |

## 🚀 Quick start

Requisiti: **JDK 21+**, **Maven 3.9+** (~2 GB di disco per dataset + indice, 6–8 GB di RAM per la valutazione).

```bash
mvn package                       # compila, esegue i 122 test, verifica copertura 100%, crea target/jts.jar
```

```bash
scripts/download-dataset.sh data  # scarica tables.tar.gz (1 GB) da GitLab LFS — non serve estrarlo
```

```bash
scripts/run-all.sh                # statistiche → indice → statistiche indice → valutazione (≈ 20 min)
```

Oppure i singoli comandi (`scripts/jts.sh` è un wrapper di `java -jar target/jts.jar` con le opzioni JVM consigliate):

```bash
scripts/jts.sh stats --data data/tables.tar.gz --out results
scripts/jts.sh index --data data/tables.tar.gz --index index --threads 4 --merge --out results
scripts/jts.sh index-stats --index index --out results --top 50
scripts/jts.sh eval --index index --out results --queries 2000 --k 10 --warmup 100 --data data/tables.tar.gz --subset 20000
```

### Ricerca

```bash
# per valori (algoritmo di default MergeList, oppure --algo mergeopt|lucene)
scripts/jts.sh search --index index --values "Roma|Milano|Napoli|Torino|Firenze" --k 10 --algo mergeopt
# usando come query una colonna già indicizzata (con tie-breaking Jaccard-aware e filtro stesso tipo)
scripts/jts.sh search --index index --column "<tableId>#0" --algo mergeopt --tie-break size --same-type
# usando come query una colonna di un CSV con normalizzazione avanzata
scripts/jts.sh search --index index --csv mia_tabella.csv --col 1 --normalizer enhanced
```

### Demo live (interfaccia web)

L'interfaccia web in [`frontend/`](frontend) (React + Vite + Tailwind + Recharts) si collega all'indice Lucene tramite il comando `serve`:

```bash
scripts/web.sh                  # Linux / macOS
.\scripts\web.ps1               # Windows (usa 'index' se esiste, altrimenti crea 'toy-index')
```

Apri `http://127.0.0.1:8080`: permette di interrogare l'indice per valori, file CSV/TSV, colonna indicizzata o `sample` casuale, concatenare ricerche cliccando su un risultato (`Usa`), ispezionare i token in comune (`Q ∩ X`) e confrontare live `MergeOpt`, `MergeList` e `Lucene`.

Per sviluppo frontend con hot-reload:
```bash
scripts/jts.sh serve --index toy-index --port 8080
cd frontend && npm install && npm run dev
```

### Demo live (CLI)

```bash
scripts/jts.sh demo --index index
```

```
jts> values Roma | Milano | Napoli | Torino | Firenze
jts> sample                 # campiona una colonna casuale e la usa come query
jts> column <tableId>#2
jts> k 5
jts> algo mergeopt          # oppure mergelist | lucene
jts> quit
```

Per provare tutto in pochi secondi senza scaricare il dataset c'è un mini data lake di esempio in
[`src/test/resources/toy`](src/test/resources/toy):

```bash
scripts/jts.sh index --data src/test/resources/toy --index toy-index
scripts/jts.sh demo --index toy-index
```

## ♻️ Riuso in altri progetti

Il sistema è pensato come **libreria**: formato dei dati, normalizzazione e algoritmo sono intercambiabili.

```java
// 1. indicizzazione (CSV, JSON Mentor, oppure una TableSource scritta da te)
try (Directory dir = FSDirectory.open(Path.of("index"));
     ColumnIndexWriter writer = new ColumnIndexWriter(dir, Normalizers.standard())) {
    writer.addAll(TableSource.open(Path.of("data/mie-tabelle")), 0, n -> {});
}

// 2. ricerca
try (JoinableTableSearch jts = JoinableTableSearch.open(Path.of("index"), Normalizers.standard())) {
    SearchResult r = jts.search(List.of("Roma", "Milano", "La Spezia"), 10);
    for (JoinResult hit : r.hits()) {
        System.out.printf("%s overlap=%d containment=%.2f%n", hit.columnId(), hit.overlap(), hit.containment());
    }
}
```

- **Nuovo formato** → implementa `TableSource` (un solo metodo: `Stream<Table> stream()`), oppure usa
  `TableSource.of(listaDiTabelle)` per dati già in memoria.
- **Diversa nozione di "valore uguale"** → passa una lambda: `ValueNormalizer n = raw -> Optional.ofNullable(raw).map(String::strip);`
- **Indice dinamico** → `addTable` fa *upsert* per id di tabella, `deleteTable` rimuove, il writer si riapre
  in append (`create=false`) e `JoinableTableSearch.refresh()` vede le modifiche senza riaprire.
- **Algoritmo** → `jts.searcher(Algorithm.MERGE_LIST | Algorithm.MERGE_OPT | Algorithm.LUCENE)`, oppure una tua `JoinSearcher`.

## 📊 Il dataset `tables`

Statistiche calcolate in streaming sull'intero archivio (`results/dataset-stats.json`, ~4,7 minuti).
Una riga è *dati* se non è composta solo da celle di intestazione; un valore è *nullo* se vuoto o segnaposto
(`-`, `n/a`, `?`, …) dopo la normalizzazione.

| Metrica | Valore |
|---|---|
| Tabelle | **550.271** |
| Colonne | **2.469.387** (2.343.639 indicizzate, le altre sono vuote) |
| Celle (righe dati) | 43.126.791 |
| Celle nulle | 7.549.136 (**17,5%**) |
| Righe per tabella | media **17,05**, mediana 8, p90 33, max 6.101 |
| Colonne per tabella | media **4,49**, mediana 4, max 28.999 |
| Valori nulli per tabella | media **13,72**; 53,9% delle tabelle ne ha almeno uno |
| Valori distinti per colonna | media **10,14**, mediana 6, p99 99 |
| Colonne senza intestazione | 313.596 (12,7%) |
| Colonne con tutti valori distinti | 1.288.424 (52,2%) — candidate chiave |
| Tipo prevalente delle colonne | testo 1.917.171, numerico 417.216, data 9.270, vuota 125.730 |

<details>
<summary><b>Distribuzioni</b> (righe, colonne, valori distinti)</summary>

| Righe dati | Tabelle | | Colonne | Tabelle | | Valori distinti | Colonne |
|---:|---:|---|---:|---:|---|---:|---:|
| 1 | 1.533 | | 2 | 1.220 | | 0 | 125.730 |
| 2 | 7.893 | | 3 | 247.756 | | 1 | 145.418 |
| 3 | 31.640 | | 4 | 182.926 | | 2 | 225.393 |
| 4 | 44.430 | | 5 | 53.519 | | 3 | 237.726 |
| 5 | 54.063 | | 6 | 23.157 | | 4–5 | 436.876 |
| 6–10 | 192.594 | | 7 | 15.159 | | 6–10 | 717.944 |
| 11–20 | 114.557 | | 8–10 | 12.605 | | 11–20 | 352.049 |
| 21–50 | 71.941 | | 11–20 | 10.374 | | 21–50 | 167.654 |
| 51–100 | 22.734 | | >20 | 3.555 | | 51–100 | 46.023 |
| >100 | 8.886 | |  |  | | >100 | 14.574 |

Le distribuzioni complete (valore per valore) sono in `results/dataset-stats.json` → `distributions`.
</details>

### L'indice invertito

| | |
|---|---|
| Colonne indicizzate | 2.343.639 in **261,4 s (4,4 min)** con 4 thread (+ 34,1 s di merge) |
| Dimensione dell'indice | **676,5 MB** (token e tipi colonna inclusi) |
| Token distinti \|U\| | 9.164.600 |
| Elementi nelle posting list | 25.033.251 (lunghezza media 2,73) |
| Token presenti in una sola colonna | 78,8% |

La distribuzione delle lunghezze delle posting list è fortemente **Zipf**: pochi token compaiono in centinaia
di migliaia di colonne (`turnout` 341.342, `majority` 233.161, `swing` 111.267, `1` 84.063, `conservative` 74.332, `2` 69.918, `informal votes` 67.973, `labour` 67.973) e sono loro a determinare il costo di MergeList.

## 🔬 Valutazione sperimentale

Tutti gli esperimenti usano **2.000 colonne query** campionate a caso dall'indice (seed 42, |Q| ≥ 5),
**k = 10** (warm-up 100 query) e **escludono dai risultati la tabella da cui proviene la query**. Report completi in [`results/`](results).

| Esperimento | Obiettivo | Metriche |
|---|---|---|
| Correttezza | `MergeList` e `MergeOpt` restituiscono *esattamente* i top-k | exact match (stessa lista, stesso ordine), overlap match, precision@k |
| Efficienza | tempo di risposta e da cosa dipende | latenza p50/p90/p99, postings letti, candidati, per fascia di \|Q\| |
| Scalabilità in k | impatto di k | latenza media/mediana per k ∈ {1, 5, 10, 50, 100} |
| Efficacia | qualità dei join trovati | overlap@1, containment@1, Jaccard@1, *header agreement*@1 (esatto e normalizzato) |
| Ablation study | contributo incrementale di ogni componente | delta su latenza/postings, Jaccard/header agreement e tempi di indicizzazione |

### Correttezza

| Confronto | Query | MergeList (array) | MergeList (HashMap) | MergeOpt (pruned) | Lucene BooleanQuery |
|---|---:|---:|---:|---:|---:|
| vs **BruteForce** (20.000 tabelle, 83.936 colonne) | 500 | **100%** | 100% | **100%** | 100% |
| vs **Lucene** (indice completo) | 2.000 | **100%** | 100% | **100%** | — |

Exact match = stessa lista di risultati nello stesso ordine (pareggi inclusi); precision@k media = 1,00 per tutti.

### Efficienza

Latenze in millisecondi sull'indice completo (JVM calda, 100 query di warm-up; 2.000 query, `k = 10`):

| Implementazione | p50 | p90 | p99 | media |
|---|---:|---:|---:|---:|
| **MergeOpt** (`docFreq↑` + pruning `tau > rem`) | **0,64** | **8,86** | 17,96 | **2,70** |
| **MergeList** (`short[]` + `TopK` primitivo) | 0,65 | 11,14 | **16,27** | 3,20 |
| Lucene `BooleanQuery` | 0,89 | 11,99 | 17,79 | 3,31 |
| MergeList (set2count `HashMap`) | 0,74 | 47,80 | 118,20 | 12,84 |

- **`MergeOpt` vs `MergeList` e Lucene**: ordinando le liste per `docFreq` crescente e passando ad `advance()` appena `tau > rem`, `MergeOpt` taglia i postings letti in media del **44,3%** (da **121.347** a **67.557**), in mediana del **42,2%** (da **2.973** a **1.719**) e al p90 del **51,3%** (da **574.659** a **279.864**), diventando **più veloce di `LuceneBooleanQuery`** sia in mediana (**0,64 vs 0,89 ms**, -29%) sia in media (**2,70 vs 3,31 ms**, -18%) sia al p90 (**8,86 vs 11,99 ms**, -26%).
- **Scalabilità in `k`** (mediana / media su 200 query): per `MergeOpt` si passa da `0,33 ms` / `1,83 ms` (`k=1`) a `0,56 ms` / `2,15 ms` (`k=10`) fino a `2,82 ms` / `3,93 ms` (`k=100`, sotto i `3,14 ms` / `4,52 ms` di Lucene).

### Efficacia

| Metrica (top-1 sull'indice `standard`) | Baseline (`DOC_ID`) | Con `--tie-break size` |
|---|---:|---:|
| Query con almeno un candidato | 94,10% | 94,10% |
| Containment \|Q∩X\|/\|Q\| ≥ 50% | 59,00% | 59,00% |
| Containment = 100% (X contiene tutta Q) | 28,40% | 28,40% |
| Overlap@1 mediano | 5 (su \|Q\| mediano 9) | 5 (invariato) |
| Containment@1 mediano | 70% | 70% |
| **Jaccard@1 mediano / medio** | 25% / 37,3% | **33% / 45,5%** (**+8 pt** mediana) |
| **Header agreement@1 esatto** | 60,6% | **64,5%** (**+3,9 pt**) |
| **Header agreement@1 normalizzato** | 66,8% | **70,1%** (**+3,3 pt**) |

L'overlap misura la joinabilità *sintattica*; l'accordo delle intestazioni (esatto e normalizzato su token) è un indizio indiretto della pertinenza semantica dei risultati.

### Ablation Study

Per isolare il contributo effettivo di ogni componente architetturale introdotto, tutte le configurazioni sono state misurate sulla stessa macchina, stesso seed (`42`), stesse 2.000 query e `k = 10`.

#### 1. Ablation — Efficienza di ricerca
| Configurazione | p50 (ms) | p90 (ms) | media (ms) | Postings letti (media / p90) | Contributo isolato |
|---|---:|---:|---:|---:|---|
| `MergeList-HashMap` | 0,74 | 47,80 | 12,84 | 121.347 / 574.659 | Baseline letterale con boxing `HashMap<Integer,int[]>` |
| `+ ArrayCounts (short[]) + TopK primitivo + StoredColumns filtrato + post-filter` (`MergeList`) | 0,65 | 11,14 | 3,20 | 121.347 / 574.659 | **4,0× più veloce in media**, **4,3× sul p90**: elimina boxing, `HashSet.contains` e decompressione di `tokens` |
| `+ docFreq↑ + Pruning (tau > rem) + advance()` (`MergeOpt`) | **0,64** | **8,86** | **2,70** | **67.557 / 279.864** | **-44,3% postings medi**, **-51,3% p90 postings**, **-20,5% p90 latenza**: evita la scansione dei token Zipf pesanti |
| *Riferimento:* `LuceneBooleanQuery` | 0,89 | 11,99 | 3,31 | 121.347 / 574.659 | `MergeOpt` supera Lucene su p50, p90 e media |

#### 2. Ablation — Efficacia dei join
| Configurazione | Query con risultati | Overlap@1 mediano | Containment@1 ≥ 50% | Jaccard@1 (mediana / media) | Header Agreement@1 (esatto / norm.) | Contributo isolato |
|---|---:|---:|---:|---:|---:|---|
| Base (`standard` + `DOC_ID`) | 94,10% | 5 | 59,00% | 25% / 37,3% | 60,6% / 66,8% | Baseline overlap puro con spareggio arbitrario su `docId` |
| `+ TieBreaker.SMALLEST_COLUMN` | 94,10% | 5 | 59,00% | **33% / 45,5%** | 64,5% / 70,1% | **+8 pt Jaccard mediana** e **+3,9 pt header agreement** a parità di overlap |
| `+ --same-type` (`ColumnType`) | 94,10% | 5 | 59,00% | **34%** / 45,5% | **64,7% / 70,3%** | Elimina match spuri cross-tipo (`NUMERIC` vs `TEXT`) migliorando Jaccard e accordo semantico |
| `+ --normalizer enhanced` (indice `enhanced`)* | **94,65%** | 6 | **62,80%** | 38% / 46,7% | 64,1% / 68,5% | **94,65% copertura query** (diacritici, migliaia, pixel wiki) e `-2,5%` token distinti `\|U\|` |

*\*Misurato sull'indice rigenerato con `--normalizer enhanced` (seed 42, 2.000 query).*

#### 3. Ablation — Indicizzazione (550.271 tabelle)
| Configurazione | Tempo indicizzazione | Speedup | Dimensione indice | Note |
|---|---:|---:|---:|---|
| Bulk `addDocuments` (`--threads 1`, `standard`) | 410,5 s | 1,00× | 690,6 MB | Elimina 550k `delete-by-term` su indice nuovo |
| `+ ParallelIndexer` (`--threads 4`, `standard` + `--merge`) | **261,4 s** (+34,1 s merge) | **1,57× (-36,3%)** | 676,5 MB | Parallelizza normalizzazione, `ColumnType` e scrittura documenti su 4 worker |
| `+ --normalizer enhanced` (`--threads 4` + `--merge`) | 289,7 s (+34,4 s merge) | 1,42× | **666,8 MB (-1,4%)** | Normalizzazione NFD/regex più ricca ma dizionario più compatto (8,94M vs 9,16M termini) |


## 🧪 Test e qualità

```bash
mvn verify     # 122 test JUnit 5 + JaCoCo: la build fallisce se la copertura scende sotto il 100%
```

| Suite | Cosa verifica |
|---|---|
| `MergeListSearcherTest` | l'**esempio delle slide** (Roma/La Spezia/Milano/Vienna → X1, X73, X11, X45), esclusione della tabella query, documenti cancellati su più segmenti, **equivalenza esatta** MergeList = Lucene = brute force su 200 query casuali |
| `ColumnIndexWriterTest` | un documento per colonna, token distinti, upsert/delete/append, soglia `minDistinct`, token troppo lunghi |
| `TableSourcesTest` | parsing del formato Mentor (header multi-riga, celle mancanti, coordinate anomale), `.gz`/`.tar.gz`, CSV/TSV |
| `NormalizersTest` | normalizzazione (NFKC, riferimenti `[1]`, punteggiatura, segnaposto nulli) |
| `StatisticsTest`, `ExperimentsTest` | istogrammi/percentili, tipi delle colonne, metriche degli esperimenti |
| `JoinableTableSearchTest`, `MainTest` | facciata, refresh dinamico, tutti i comandi della CLI e la demo interattiva |

Report di copertura: `target/site/jacoco/index.html`.

## 🧗 Sfide affrontate

| Sfida | Soluzione |
|---|---|
| **15 GB di JSON** (1 GB compresso) | lettura in streaming direttamente dal `.tar.gz` (commons-compress), memoria costante, nessuna estrazione |
| **Ricostruire le tabelle** dalle celle con coordinate | righe di sola intestazione → header (anche su più righe: `City / Name`); righe miste → dati; celle mancanti → `null`; coordinate negative ignorate |
| **Quando due valori sono "uguali"?** | normalizzatore configurabile: NFKC, minuscolo, rimozione note `[1]`, spazi, punteggiatura ai bordi, segnaposto nulli |
| **Limiti di Lucene** | termini ≤ 32 KB → valori > 1000 caratteri non indicizzati; `BooleanQuery` con migliaia di clausole → `maxClauseCount` alzato |
| **Pareggi** (overlap piccoli e molto frequenti) | ordine totale deterministico (overlap ↓, docId ↑) comune a tutte le implementazioni ⇒ confronto *esatto* con la ground truth |
| **Ground truth** su 2,3 M colonne | brute force in memoria su un sottoinsieme di 20.000 tabelle + confronto con Lucene sull'indice completo |
| **Token "pesanti"** (posting list fino a 341.342 colonne) | `set2count` ad array denso riutilizzato al posto della `HashMap` (niente boxing, azzeramento in O(candidati)) |
| **Valutazione onesta** | la tabella della query è esclusa dai risultati, altrimenti il top-1 sarebbe la colonna stessa |
| **Riusabilità** | interfacce `TableSource`, `ValueNormalizer`, `JoinSearcher`; indice dinamico (upsert/delete/refresh) |


## 📁 Struttura del repository

```
├── pom.xml
├── src/main/java/it/uniroma3/idd/jts/   codice (model, io, normalize, index, search, stats, eval, web, cli)
├── src/test/java/...                     127 test JUnit 5 (100% linee e branch)
├── src/test/resources/toy/               mini data lake di esempio (CSV/TSV)
├── frontend/                             interfaccia web interattiva (React + Vite + Tailwind + Recharts)
├── scripts/                              download dataset, wrapper CLI, demo web, pipeline completa
├── results/                              report JSON/CSV degli esperimenti sul dataset completo
└── presentation/                         presentazione (.pptx) e script che la genera dai risultati
```

## 🎤 Presentazione

[`presentation/Homework5-JoinableTableSearch.pptx`](presentation/Homework5-JoinableTableSearch.pptx) — 25 slide (~20 minuti):
problema, statistiche del dataset, architettura, MergeList e MergeOpt su Lucene, sfide, esperimenti (correttezza, efficienza, efficacia, ablation study), demo live.
È generata dai report in `results/`, quindi si aggiorna rieseguendo gli esperimenti:

```bash
cd presentation && npm install && npm run build
```
