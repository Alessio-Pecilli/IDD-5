<div align="center">

# 🔗 Joinable Table Search con MergeList

**Homework 5 — Ingegneria dei Dati (Università Roma Tre)**

Gruppo: **Alessio Pecilli · Matteo Cerretani · Alessio Natale Scarpa**

Implementazione in **Java 21** dell'algoritmo **MergeList** per la *top-k overlap set similarity search*
su **Apache Lucene 10**, valutata sulle **550.271 tabelle** del dataset `tables` del progetto Mentor.

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Lucene](https://img.shields.io/badge/Apache%20Lucene-10.3-blue?logo=apache)
![Tests](https://img.shields.io/badge/tests-107%20passed-brightgreen)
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

Il cuore è in [`MergeListSearcher`](src/main/java/it/uniroma3/idd/jts/search/MergeListSearcher.java).
Per confronto sono implementati anche:

- **`LuceneQuerySearcher`** — baseline: `BooleanQuery` con una clausola `SHOULD ConstantScoreQuery(values:x)`
  per token, così lo score di Lucene è esattamente |Q ∩ X|;
- **`BruteForceSearcher`** — ground truth in memoria, confronta Q con *ogni* colonna.

A parità di overlap tutti e tre ordinano per docId crescente: i risultati devono coincidere **identici**.

## 🏗️ Architettura

```
            ┌───────────────┐   ┌────────────────┐   ┌─────────────────────┐
 dataset ──▶│  TableSource  │──▶│ ValueNormalizer│──▶│  ColumnIndexWriter  │──▶  indice Lucene
 (JSON/CSV) │ (pluggabile)  │   │ (pluggabile)   │   │ upsert / delete     │     valore → colonne
            └───────────────┘   └────────────────┘   └─────────────────────┘
                                                                │
   query (valori / colonna / CSV) ──▶ JoinableTableSearch ──▶ JoinSearcher ──▶ top-k JoinResult
                                       (facciata)             ├─ MergeListSearcher
                                                              ├─ LuceneQuerySearcher
                                                              └─ BruteForceSearcher
```

| Package | Contenuto |
|---|---|
| `model` | `Table`, `Column` (valori grezzi + estrazione dei token) |
| `io` | `TableSource` (interfaccia), `WikiTablesJsonSource` (formato Mentor, anche `.gz`/`.tar.gz`), `CsvTableSource` (CSV/TSV, file o cartella) |
| `normalize` | `ValueNormalizer` (interfaccia funzionale), `Normalizers` (`standard`, `lowercase`, `exact`) |
| `index` | `ColumnIndexWriter`, `IndexFields` |
| `search` | `JoinSearcher`, `MergeListSearcher`, `LuceneQuerySearcher`, `BruteForceSearcher`, `JoinResult`, `SearchResult` |
| `stats` | `DatasetStatistics`, `IndexStatistics`, `Histogram`, `ColumnType` |
| `eval` | `QuerySampler`, `Experiments` (correttezza, efficienza, efficacia) |
| `cli` | `Main` (comandi `stats`, `index`, `index-stats`, `search`, `eval`, `demo`) |

## 🚀 Quick start

Requisiti: **JDK 21+**, **Maven 3.9+** (~2 GB di disco per dataset + indice, 6–8 GB di RAM per la valutazione).

```bash
mvn package                       # compila, esegue i 107 test, verifica copertura 100%, crea target/jts.jar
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
scripts/jts.sh index --data data/tables.tar.gz --index index --merge --out results
scripts/jts.sh index-stats --index index --out results --top 50
scripts/jts.sh eval --index index --out results --queries 2000 --k 10 --data data/tables.tar.gz --subset 20000
```

### Ricerca

```bash
# per valori
scripts/jts.sh search --index index --values "Roma|Milano|Napoli|Torino|Firenze" --k 10
# usando come query una colonna già indicizzata (la sua tabella viene esclusa)
scripts/jts.sh search --index index --column "<tableId>#0" --algo lucene
# usando come query una colonna di un CSV
scripts/jts.sh search --index index --csv mia_tabella.csv --col 1
```

### Demo live

```bash
scripts/jts.sh demo --index index
```

```
jts> values Roma | Milano | Napoli | Torino | Firenze
jts> sample                 # campiona una colonna casuale e la usa come query
jts> column <tableId>#2
jts> k 5
jts> algo lucene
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
- **Algoritmo** → `jts.searcher(Algorithm.MERGE_LIST | Algorithm.LUCENE)`, oppure una tua `JoinSearcher`.

## 📊 Il dataset `tables`

Statistiche calcolate in streaming sull'intero archivio (`results/dataset-stats.json`, ~3,5 minuti).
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
| Colonne indicizzate | 2.343.639 in **4,4 min** (+ 17 s di merge) |
| Dimensione dell'indice | **661 MB** (token delle colonne memorizzati inclusi) |
| Token distinti \|U\| | 9.164.600 |
| Elementi nelle posting list | 25.033.251 (lunghezza media 2,73) |
| Token presenti in una sola colonna | 78,8% |

La distribuzione delle lunghezze delle posting list è fortemente **Zipf**: pochi token compaiono in centinaia
di migliaia di colonne (`turnout` 341.342, `majority` 233.161, `swing` 111.267, `1` 84.063, `conservative` 74.332, `2` 69.918, `informal votes` 67.973, `labour` 67.973) e sono loro a determinare il costo di MergeList.

## 🔬 Valutazione sperimentale

Tutti gli esperimenti usano **2.000 colonne query** campionate a caso dall'indice (seed 42, |Q| ≥ 5),
**k = 10** e **escludono dai risultati la tabella da cui proviene la query**. Report completi in [`results/`](results).

| Esperimento | Obiettivo | Metriche |
|---|---|---|
| Correttezza | MergeList restituisce *esattamente* i top-k | exact match (stessa lista, stesso ordine), overlap match, precision@k |
| Efficienza | tempo di risposta e da cosa dipende | latenza p50/p90/p99, postings letti, candidati, per fascia di \|Q\| |
| Scalabilità in k | impatto di k | latenza media per k ∈ {1, 5, 10, 50, 100} |
| Efficacia | qualità dei join trovati | overlap@1, containment@1, Jaccard@1, *header agreement*@1 |

### Correttezza

| Confronto | Query | MergeList (array) | MergeList (HashMap) | Lucene BooleanQuery |
|---|---:|---:|---:|---:|
| vs **BruteForce** (20.000 tabelle, 83.936 colonne) | 500 | **100%** | 100% | 100% |
| vs **Lucene** (indice completo) | 2.000 | **100%** | 100% | — |

Exact match = stessa lista di risultati nello stesso ordine (pareggi inclusi); precision@k media = 1,00 per tutti.

### Efficienza

Latenze in millisecondi sull'indice completo (JVM calda, 100 query di warm-up; macchina con 4 vCPU e 15 GB di RAM):

| Implementazione | p50 | p90 | p99 | media |
|---|---:|---:|---:|---:|
| **MergeList** (set2count ad array) | 0,46 | 9,9 | 18,0 | 2,85 |
| MergeList (set2count `HashMap`) | 0,53 | 32,2 | 55,8 | 8,39 |
| Lucene `BooleanQuery` | 0,66 | 7,3 | 11,0 | 2,06 |

- Per query si leggono in mediana **3.915 postings** (p90 574.512) e si toccano
  2.851 candidati (max 381.309): il costo dipende dalla **lunghezza delle posting list** lette, non da |Ω|.
- La versione letterale con `HashMap<Integer,int[]>` paga boxing e un oggetto per candidato: l'array denso riutilizzato
  (azzerato solo sulle celle toccate) è **2,9× più veloce in media** con risultati identici.
- Lucene, con lo scoring *document-at-a-time* a blocchi, ha la coda più corta (p99); MergeList ha la mediana migliore.
- **k** incide poco: MergeList legge comunque tutte le posting list, k pesa solo sull'heap finale
  (media 1,9 ms con k=1, 3,4 ms con k=100).

### Efficacia

| Metrica (top-1 di MergeList) | Valore |
|---|---:|
| Query con almeno un candidato | 94,1% |
| Containment \|Q∩X\|/\|Q\| ≥ 50% | 59,9% |
| Containment = 100% (X contiene tutta Q) | 29,3% |
| Overlap@1 mediano | 5 (su \|Q\| mediano 9) |
| Containment@1 mediano | 70% |
| Stessa intestazione della query (*header agreement*) | 60,0% su 1.603 query confrontabili |

L'overlap misura la joinabilità *sintattica*; l'accordo delle intestazioni è un indizio indiretto della pertinenza semantica
dei risultati (ad esempio colonne `Capital` / `City` per una query di città).


## 🧪 Test e qualità

```bash
mvn verify     # 107 test JUnit 5 + JaCoCo: la build fallisce se la copertura scende sotto il 100%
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
├── src/main/java/it/uniroma3/idd/jts/   codice (model, io, normalize, index, search, stats, eval, cli)
├── src/test/java/...                     107 test JUnit 5
├── src/test/resources/toy/               mini data lake di esempio (CSV/TSV)
├── scripts/                              download dataset, wrapper CLI, pipeline completa
├── results/                              report JSON/CSV degli esperimenti sul dataset completo
└── presentation/                         presentazione (.pptx) e script che la genera dai risultati
```

## 🎤 Presentazione

[`presentation/Homework5-JoinableTableSearch.pptx`](presentation/Homework5-JoinableTableSearch.pptx) — 22 slide (~20 minuti):
problema, statistiche del dataset, architettura, MergeList su Lucene, sfide, esperimenti (obiettivi, metriche, risultati), demo live.
È generata dai report in `results/`, quindi si aggiorna rieseguendo gli esperimenti:

```bash
cd presentation && npm install && npm run build
```
