import router from '@ohos.router';
import picker from '@ohos.file.picker';
import fs from '@ohos.file.fs';

/**
 * PadReaderPro for HarmonyOS NEXT (ArkTS).
 * Library page: import TXT/EPUB/PDF books from the file picker and open
 * them in the reader. The Android build remains the full-featured version;
 * this native project is the base for the HarmonyOS AppGallery release.
 */
@Entry
@Component
struct Index {
  @State books: string[] = [];

  async importBook(): Promise<void> {
    const documentPicker = new picker.DocumentViewPicker();
    const options = new picker.DocumentSelectOptions();
    options.maxSelectNumber = 20;
    const uris = await documentPicker.select(options);
    for (const uri of uris) {
      const name = uri.split('/').pop() ?? '未命名书籍';
      if (!this.books.includes(name)) {
        this.books.push(name);
      }
    }
    this.books = [...this.books];
  }

  build() {
    Column() {
      Row() {
        Column() {
          Text('书架')
            .fontSize(34)
            .fontWeight(FontWeight.Bold)
          Text(this.books.length === 0 ? '还没有书' : `共 ${this.books.length} 本`)
            .fontSize(15)
            .fontColor('#8E8E93')
        }
        .alignItems(HorizontalAlign.Start)
        Blank()
        Button('导入书籍')
          .borderRadius(22)
          .backgroundColor('#007AFF')
          .onClick(() => this.importBook())
      }
      .width('100%')
      .padding({ left: 24, right: 24, top: 20, bottom: 12 })

      if (this.books.length === 0) {
        Column() {
          Text('导入一本书开始阅读')
            .fontSize(20)
            .fontWeight(FontWeight.Medium)
          Text('支持 PDF、EPUB、TXT、MOBI 等格式')
            .fontSize(15)
            .fontColor('#8E8E93')
            .margin({ top: 8 })
        }
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else {
        List({ space: 16 }) {
          ForEach(this.books, (book: string) => {
            ListItem() {
              Row() {
                Text(book)
                  .fontSize(17)
                  .layoutWeight(1)
                  .maxLines(2)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })
                Text('›')
                  .fontSize(22)
                  .fontColor('#C7C7CC')
              }
              .width('100%')
              .padding(18)
              .backgroundColor(Color.White)
              .borderRadius(16)
              .onClick(() => {
                router.pushUrl({ url: 'pages/Reader', params: { title: book } });
              })
            }
          }, (book: string) => book)
        }
        .layoutWeight(1)
        .padding({ left: 24, right: 24 })
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F2F2F7')
  }
}
