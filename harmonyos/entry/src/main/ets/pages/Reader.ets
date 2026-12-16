import { router } from '@kit.ArkUI';
import { fileIo as fs } from '@kit.CoreFileKit';
import { util } from '@kit.ArkTS';
import { Book, ReaderSettings, BACKGROUNDS } from '../common/Models';
import { Typesetter } from '../common/Typesetter';

interface ReaderParams { book: Book }

@Entry
@Component
struct Reader {
  @State book: Book | null = null;
  @State pages: string[][] = [[]];
  @State page: number = 0;
  @State showChrome: boolean = true;
  @State showSettings: boolean = false;
  @State settings: ReaderSettings = BACKGROUNDS[1];
  @State error: string = '';

  aboutToAppear(): void {
    const params = router.getParams() as ReaderParams;
    this.book = params.book;
    this.page = params.book.lastPage;
    this.loadBook();
  }

  async loadBook(): Promise<void> {
    if (!this.book) return;
    if (this.book.format !== 'txt' && this.book.format !== 'md') {
      this.error = '鸿蒙版 PDF/EPUB 解析移植中，当前先支持 TXT/MD 阅读';
      return;
    }
    try {
      const file = await fs.open(this.book.uri, fs.OpenMode.READ_ONLY);
      const stat = await fs.stat(this.book.uri);
      const buffer = new ArrayBuffer(stat.size);
      await fs.read(file.fd, buffer);
      await fs.close(file.fd);
      const decoder = util.TextDecoder.create('utf-8', { ignoreBOM: true });
      const text = decoder.decodeWithStream(new Uint8Array(buffer), { stream: false });
      const paras = Typesetter.paragraphs(text);
      this.pages = Typesetter.paginate(paras, 1400);
      this.page = Math.min(this.page, this.pages.length - 1);
    } catch (e) {
      this.error = '打开书籍失败，请重新导入';
    }
  }

  turn(delta: number): void {
    this.page = Math.max(0, Math.min(this.pages.length - 1, this.page + delta));
  }

  build() {
    Stack() {
      Column() {
        if (this.error) {
          Text(this.error).fontSize(17).fontColor(this.settings.textColor)
            .margin({ top: 120, left: 48, right: 48 })
        } else {
          Column() {
            ForEach(this.pages[this.page], (para: string) => {
              Text(para)
                .fontSize(this.settings.fontSize)
                .lineHeight(this.settings.fontSize * this.settings.lineHeight)
                .fontColor(this.settings.textColor)
                .margin({ bottom: 14 })
            }, (para: string) => para.substring(0, 40))
          }
          .width('100%').height('100%')
          .padding({
            left: this.settings.margin, right: this.settings.margin,
            top: 72, bottom: 64
          })
          .alignItems(HorizontalAlign.Start)
        }
      }
      .width('100%').height('100%')
      .backgroundColor(this.settings.background)
      .onClick((event: ClickEvent) => {
        const width = 1200;
        if (event.x < width * 0.28) this.turn(-1);
        else if (event.x > width * 0.72) this.turn(1);
        else this.showChrome = !this.showChrome;
      })

      if (this.showChrome) {
        Row() {
          Button('‹ 书架').backgroundColor(Color.Transparent)
            .fontColor(this.settings.textColor).fontSize(17)
            .onClick(() => router.back())
          Blank()
          Text(this.book?.title ?? '').fontSize(16).fontWeight(FontWeight.Medium)
            .fontColor(this.settings.textColor).maxLines(1)
          Blank()
          Button('Aa').backgroundColor(Color.Transparent)
            .fontColor(this.settings.textColor).fontSize(17)
            .onClick(() => { this.showSettings = !this.showSettings; })
        }
        .width('88%')
        .padding({ left: 16, right: 16, top: 10, bottom: 10 })
        .backgroundColor('#EDEDF0')
        .borderRadius(18)
        .position({ x: '6%', y: 16 })
      }

      if (this.showChrome) {
        Row() {
          Button('‹').backgroundColor(Color.Transparent)
            .fontColor(this.settings.textColor).fontSize(20)
            .onClick(() => this.turn(-1))
          Text(`第 ${this.page + 1} / ${this.pages.length} 页`)
            .fontSize(14).fontColor(this.settings.textColor)
            .layoutWeight(1).textAlign(TextAlign.Center)
          Button('›').backgroundColor(Color.Transparent)
            .fontColor(this.settings.textColor).fontSize(20)
            .onClick(() => this.turn(1))
        }
        .width('88%')
        .padding({ left: 16, right: 16, top: 10, bottom: 10 })
        .backgroundColor('#EDEDF0')
        .borderRadius(18)
        .position({ x: '6%', y: '92%' })
      }

      if (this.showSettings) {
        Column() {
          Text('背景颜色').fontSize(16).fontWeight(FontWeight.Medium)
          Row({ space: 14 }) {
            ForEach(BACKGROUNDS, (bg: ReaderSettings) => {
              Column() {
                Circle({ width: 44, height: 44 })
                  .fill(bg.background)
                  .stroke(this.settings.backgroundName === bg.backgroundName ? '#007AFF' : '#C7C7CC')
                  .strokeWidth(2)
                Text(bg.backgroundName).fontSize(12).margin({ top: 4 })
              }.onClick(() => {
                this.settings = { ...this.settings, background: bg.background,
                  textColor: bg.textColor, backgroundName: bg.backgroundName };
              })
            }, (bg: ReaderSettings) => bg.backgroundName)
          }.margin({ top: 10, bottom: 16 })
          Row() {
            Text('字号').fontSize(16)
            Blank()
            Button('A-').onClick(() => {
              this.settings = { ...this.settings, fontSize: Math.max(14, this.settings.fontSize - 1) };
            })
            Text(`${this.settings.fontSize}`).fontSize(16).margin({ left: 12, right: 12 })
            Button('A+').onClick(() => {
              this.settings = { ...this.settings, fontSize: Math.min(30, this.settings.fontSize + 1) };
            })
          }.width('100%')
        }
        .width('70%')
        .padding(22)
        .backgroundColor(Color.White)
        .borderRadius(20)
        .position({ x: '15%', y: '18%' })
        .alignItems(HorizontalAlign.Start)
      }
    }
    .width('100%').height('100%')
  }
}
