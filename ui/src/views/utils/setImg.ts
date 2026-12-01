const safeTags = new Set('p br b strong i em u s span div ol ul li table thead tbody tr td th sub sup blockquote img h1 h2 h3 h4 hr pre code'.split(' '));

export function setImg(html?: string | null) {
  if (!html) return '';
  const template = document.createElement('template');
  template.innerHTML = html;
  template.content.querySelectorAll('script,style,iframe,object,embed,svg,math,template').forEach(node => node.remove());
  for (const element of Array.from(template.content.querySelectorAll('*'))) {
    const tag = element.tagName.toLowerCase();
    if (!safeTags.has(tag)) { element.replaceWith(...Array.from(element.childNodes)); continue; }
    const src = element.getAttribute('src');
    const alt = element.getAttribute('alt');
    for (const attribute of Array.from(element.attributes)) {
      if (['rowspan','colspan'].includes(attribute.name) && ['td','th'].includes(tag) && /^\d{1,2}$/.test(attribute.value)) continue;
      element.removeAttribute(attribute.name);
    }
    if (tag === 'img') {
      try {
        const url = new URL(src || '', 'https://tiku.fenbi.com');
        if (!src || !['https:', 'http:'].includes(url.protocol) || url.username || url.password) throw Error();
        url.protocol = 'https:'; element.setAttribute('src', url.href);
        if (alt) element.setAttribute('alt', alt);
      } catch { element.remove(); }
    }
  }
  return template.innerHTML;
}
