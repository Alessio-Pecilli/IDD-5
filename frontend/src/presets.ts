export interface QueryPreset {
  id: string;
  label: string;
  description: string;
  values: string[];
}

export const QUERY_PRESETS: QueryPreset[] = [
  {
    id: 'italian-cities',
    label: 'Città italiane',
    description: 'Esempio delle slide (funziona sia su toy-index che su Mentor)',
    values: ['Roma', 'Milano', 'Napoli', 'Torino', 'Firenze', 'La Spezia'],
  },
  {
    id: 'european-capitals',
    label: 'Capitali europee',
    description: 'Capitali europee',
    values: ['Roma', 'Parigi', 'Vienna', 'Berlino', 'Madrid'],
  },
  {
    id: 'noisy-values',
    label: 'Test normalizzazione',
    description: 'Valori con riferimenti [1], spazi, punteggiatura e nulli',
    values: ['ROMA [1]', '  milano  ', 'Napoli.', 'La  Spezia', 'n/a', '-', '?'],
  },
  {
    id: 'mentor-zipf',
    label: 'Token frequenti (Mentor)',
    description: 'Posting list lunghe sul dataset Mentor (utile per osservare il pruning)',
    values: ['turnout', 'majority', 'swing', 'conservative', 'labour', 'liberal'],
  },
];

export const SAMPLE_CSV_NAME = 'esempio_citta.csv';

export const SAMPLE_CSV_CONTENT = `codice,citta,regione,passeggeri_mln
FCO,Roma,Lazio,40.5
MXP,Milano,Lombardia,26.1
NAP,Napoli,Campania,12.4
TRN,Torino,Piemonte,4.5
FLR,Firenze,Toscana,3.1
PSA,Pisa,Toscana,5.1
GOA,Genova,Liguria,1.3
`;
