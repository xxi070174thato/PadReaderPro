import router from '@ohos.router';

/**
 * Reader page scaffold: paged text, background themes and font size.
 * Full parsing (EPUB/MOBI/PDF), smart typesetting, highlights and
 * handwriting annotation are ported from the Android core step by step.
 */
@Entry
@Component
struct Reader {
  @State title: string = '';
  @State fontSize: number = 19;
  @State background: string = '#F7F0DD';
  @State pageText: string = '正文将在这里按屏分页显示，一屏一页，不在页内滚动。';

  aboutToAppear(): void {
    const params = router.getParams() as Record<string, string>;
    this.title = params['title'] ?? '';
  }

  build() {
    Column() {
      Row() {
        Text('‹ 返回')
          .fontSize(17)
          .fontColor('#007AFF')
          .onClick(() => router.back())
        Blank()
        Text(this.title)
          .fontSize(15)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        Blank()
        Text('Aa')
          .fontSize(17)
          .fontColor('#007AFF')
          .onClick(() => {
            this.fontSize = this.fontSize >= 26 ? 16 : this.fontSize + 2;
          })
      }
      .width('100%')
      .padding({ left: 20, right: 20, top: 14, bottom: 14 })

      Text(this.pageText)
        .fontSize(this.fontSize)
        .lineHeight(this.fontSize * 1.65)
        .padding({ left: 40, right: 40, top: 28, bottom: 28 })
        .layoutWeight(1)
        .width('100%')
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.background)
  }
}
