import { preferences } from '@kit.ArkData';
import { Book } from './Models';

const STORE = 'padreader_books';
const KEY = 'books_json';

export class BookStore {
  static async load(context: Context): Promise<Book[]> {
    const store = await preferences.getPreferences(context, STORE);
    const raw = await store.get(KEY, '[]') as string;
    try { return JSON.parse(raw) as Book[]; } catch (e) { return []; }
  }
  static async save(context: Context, books: Book[]): Promise<void> {
    const store = await preferences.getPreferences(context, STORE);
    await store.put(KEY, JSON.stringify(books));
    await store.flush();
  }
}
