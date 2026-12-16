export interface Book {
  id: string;
  title: string;
  uri: string;
  format: string;
  addedAt: number;
  progress: number;
  lastPage: number;
}

export interface ReaderSettings {
  fontSize: number;
  lineHeight: number;
  margin: number;
  background: string;
  textColor: string;
  backgroundName: string;
}

export const BACKGROUNDS: ReaderSettings[] = [
  { fontSize: 19, lineHeight: 1.7, margin: 48, background: '#FFFFFF', textColor: '#1A1A1A', backgroundName: '纯白' },
  { fontSize: 19, lineHeight: 1.7, margin: 48, background: '#F7F0DF', textColor: '#3B2F1E', backgroundName: '暖纸' },
  { fontSize: 19, lineHeight: 1.7, margin: 48, background: '#E3EDD8', textColor: '#24301F', backgroundName: '护眼绿' },
  { fontSize: 19, lineHeight: 1.7, margin: 48, background: '#1C1C1E', textColor: '#E8E8E8', backgroundName: '夜间' },
];
