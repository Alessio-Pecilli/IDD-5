<div align="center">

# 🔗 Joinable Table Search con MergeList

**Homework 5 — Ingegneria dei Dati (Università Roma Tre)**

Implementazione in **Java 21** dell'algoritmo **MergeList** per la *top-k overlap set similarity search*
su **Apache Lucene 10**, valutata sulle **550.271 tabelle** del dataset `tables` del progetto Mentor.

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Lucene](https://img.shields.io/badge/Apache%20Lucene-10.3-blue?logo=apache)
![Tests](https://img.shields.io/badge/tests-105%20passed-brightgreen)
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
mvn package                       # compila, esegue i 105 test, verifica copertura 100%, crea target/jts.jar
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

<!-- RESULTS -->

## 🧪 Test e qualità

```bash
mvn verify     # 105 test JUnit 5 + JaCoCo: la build fallisce se la copertura scende sotto il 100%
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

<!-- CHALLENGES -->

## 📁 Struttura del repository

```
├── pom.xml
├── src/main/java/it/uniroma3/idd/jts/   codice (model, io, normalize, index, search, stats, eval, cli)
├── src/test/java/...                     105 test JUnit 5
├── src/test/resources/toy/               mini data lake di esempio (CSV/TSV)
├── scripts/                              download dataset, wrapper CLI, pipeline completa
├── results/                              report JSON/CSV degli esperimenti sul dataset completo
└── presentation/                         presentazione (.pptx) e script che la genera dai risultati
```
