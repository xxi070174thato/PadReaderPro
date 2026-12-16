import { router } from '@kit.ArkUI';
import { picker } from '@kit.CoreFileKit';
import { Book } from '../common/Models';
import { BookStore } from '../common/BookStore';

@Entry
@Component
struct Index {
  @State books: Book[] = [];

  aboutToAppear(): void {
    BookStore.load(this.getUIContext().getHostContext() as Context).then((books: Book[]) => {
      this.books = books;
    });
  }

  async importBooks(): Promise<void> {
    const documentPicker = new picker.DocumentViewPicker();
    const options = new picker.DocumentSelectOptions();
    options.maxSelectNumber = 20;
    const uris: string[] = await documentPicker.select(options);
    for (const uri of uris) {
      const name = decodeURIComponent(uri.split('/').pop() ?? '未命名书籍');
      const format = (name.split('.').pop() ?? '').toLowerCase();
      if (!this.books.some((b: Book) => b.uri === uri)) {
        this.books.push({
          id: `${Date.now()}-${this.books.length}`,
          title: name.replace(/\.[^.]+$/, ''),
          uri: uri,
          format: format,
          addedAt: Date.now(),
          progress: 0,
          lastPage: 0
        });
      }
    }
    this.books = [...this.books];
    await BookStore.save(this.getUIContext().getHostContext() as Context, this.books);
  }

  build() {
    Column() {
      Row() {
        Column() {
          Text('书架').fontSize(34).fontWeight(FontWeight.Bold)
          Text(this.books.length === 0 ? '还没有书' : `共 ${this.books.length} 本`)
            .fontSize(15).fontColor('#8E8E93')
        }.alignItems(HorizontalAlign.Start)
        Blank()
        Button('导入书籍').borderRadius(22).backgroundColor('#007AFF')
          .onClick(() => { this.importBooks(); })
      }
      .width('100%')
      .padding({ left: 24, right: 24, top: 20, bottom: 12 })

      if (this.books.length === 0) {
        Column() {
          Text('导入一本书开始阅读').fontSize(20).fontWeight(FontWeight.Medium)
          Text('支持 PDF、EPUB、TXT、MOBI 等格式')
            .fontSize(15).fontColor('#8E8E93').margin({ top: 8 })
        }.layoutWeight(1).justifyContent(FlexAlign.Center)
      } else {
        Grid() {
          ForEach(this.books, (book: Book) => {
            GridItem() {
              Column() {
                Column() {
                  Text(book.title).fontSize(16).fontWeight(FontWeight.Medium)
                    .maxLines(3).textOverflow({ overflow: TextOverflow.Ellipsis })
                  Blank()
                  Text(book.format.toUpperCase()).fontSize(11).fontColor('#8E8E93')
                }
                .width('100%').height(190).padding(14)
                .backgroundColor(Color.White).borderRadius(10)
                .alignItems(HorizontalAlign.Start)
                Text(book.progress > 0 ? `已读 ${Math.round(book.progress * 100)}%` : '未开始')
                  .fontSize(12).fontColor('#8E8E93').margin({ top: 6 })
              }
              .onClick(() => {
                router.pushUrl({ url: 'pages/Reader', params: { book: book } });
              })
            }
          }, (book: Book) => book.id)
        }
        .columnsTemplate('1fr 1fr 1fr 1fr')
        .columnsGap(18).rowsGap(18)
        .layoutWeight(1)
        .padding({ left: 24, right: 24, bottom: 24 })
      }
    }
    .width('100%').height('100%')
    .backgroundColor('#F2F2F7')
  }
}
