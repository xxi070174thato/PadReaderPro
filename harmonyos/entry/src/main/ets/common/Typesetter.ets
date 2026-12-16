/** Smart typesetting ported from the Android SmartTypesetter core rules. */
export class Typesetter {
  static cleanText(text: string): string {
    let t = text.replace(/\s+/g, ' ').trim();
    // English spacing around punctuation
    t = t.replace(/([A-Za-z])([,.!?;:])/g, '$1$2');
    t = t.replace(/([,.!?;:])([A-Za-z])/g, '$1 $2');
    // Pangu spacing between CJK and Latin/digits
    t = t.replace(/([\u4e00-\u9fff])([A-Za-z0-9])/g, '$1 $2');
    t = t.replace(/([A-Za-z0-9])([\u4e00-\u9fff])/g, '$1 $2');
    // Chapter heading normalisation
    t = t.replace(/^CHAPTER(ONE|TWO|THREE|FOUR|FIVE|SIX|SEVEN|EIGHT|NINE|TEN)\b/i, 'CHAPTER $1');
    return t;
  }

  static paragraphs(raw: string): string[] {
    return raw.split(/\n\s*\n|\r\n\s*\r\n/)
      .map((p: string) => Typesetter.cleanText(p.replace(/\n/g, '')))
      .filter((p: string) => p.length > 0);
  }

  /** Whole-book pagination: overflow goes to the next page, no inner scroll. */
  static paginate(paras: string[], charsPerPage: number): string[][] {
    const pages: string[][] = [];
    let page: string[] = [];
    let used = 0;
    for (const para of paras) {
      if (used + para.length > charsPerPage && page.length > 0) {
        pages.push(page);
        page = [];
        used = 0;
      }
      page.push(para);
      used += para.length;
    }
    if (page.length > 0) pages.push(page);
    return pages.length > 0 ? pages : [[]];
  }
}
