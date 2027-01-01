use regex::Regex;
use scraper::{ElementRef, Html, Node, Selector};
use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;
use url::Url;

pub const DEFAULT_MAX_CHARS: usize = 24_000;
pub const MIN_MAX_CHARS: usize = 1_000;
pub const MAX_MAX_CHARS: usize = 80_000;
const MIN_MAIN_CONTENT_CHARS: usize = 160;
const MAX_HEADINGS: usize = 16;
const MAX_LINKS: usize = 20;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParsedWebLink {
    pub text: String,
    pub url: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParsedHtmlResult {
    pub title: String,
    pub site_name: String,
    pub description: String,
    pub author: String,
    pub published_at: String,
    pub image_url: String,
    pub lang: String,
    pub excerpt: String,
    pub markdown: String,
    pub headings: Vec<String>,
    pub links: Vec<ParsedWebLink>,
    pub char_count: u32,
    pub word_count: u32,
    pub reading_minutes: u32,
    pub truncated: bool,
}

struct CompiledRegexes {
    content_hint: Regex,
    code_lang: Regex,
    multi_ws: Regex,
    trailing_spaces: Regex,
    multi_newlines: Regex,
    latin_word: Regex,
    fence_block: Regex,
    md_image: Regex,
    md_link: Regex,
    md_heading: Regex,
}

fn regexes() -> &'static CompiledRegexes {
    static RE: OnceLock<CompiledRegexes> = OnceLock::new();
    RE.get_or_init(|| CompiledRegexes {
        content_hint: Regex::new(
            r"(?i)\b(?:markdown-body|article-content|post-content|entry-content|doc-content|prose|rich_media_content|js_content)\b",
        )
        .expect("content_hint regex"),
        code_lang: Regex::new(r"(?i)(?:language|lang)-([a-zA-Z0-9_+#.-]+)")
            .expect("code_lang regex"),
        multi_ws: Regex::new(r"\s+").expect("multi_ws regex"),
        trailing_spaces: Regex::new(r"[ \t]+\n").expect("trailing_spaces regex"),
        multi_newlines: Regex::new(r"\n{3,}").expect("multi_newlines regex"),
        latin_word: Regex::new(r"[A-Za-z0-9]+(?:['’-][A-Za-z0-9]+)*").expect("latin_word regex"),
        fence_block: Regex::new(r"(?s)```.*?```").expect("fence_block regex"),
        md_image: Regex::new(r"!\[[^\]]*\]\([^)]*\)").expect("md_image regex"),
        md_link: Regex::new(r"\[([^\]]+)\]\([^)]*\)").expect("md_link regex"),
        md_heading: Regex::new(r"(?m)^#{1,6}\s+").expect("md_heading regex"),
    })
}

struct CompiledSelectors {
    html: Selector,
    meta: Selector,
    title: Selector,
    h1: Selector,
    time: Selector,
    body: Selector,
    article: Selector,
    main_or_role: Selector,
    container: Selector,
    code: Selector,
}

fn selectors() -> &'static CompiledSelectors {
    static SEL: OnceLock<CompiledSelectors> = OnceLock::new();
    SEL.get_or_init(|| CompiledSelectors {
        html: Selector::parse("html").expect("html selector"),
        meta: Selector::parse("meta").expect("meta selector"),
        title: Selector::parse("title").expect("title selector"),
        h1: Selector::parse("h1").expect("h1 selector"),
        time: Selector::parse("time").expect("time selector"),
        body: Selector::parse("body").expect("body selector"),
        article: Selector::parse("article").expect("article selector"),
        main_or_role: Selector::parse("main, [role='main']").expect("main selector"),
        container: Selector::parse("div, section, article, main").expect("container selector"),
        code: Selector::parse("code").expect("code selector"),
    })
}

fn clamp_max_chars(raw: Option<usize>) -> usize {
    match raw {
        Some(v) => v.clamp(MIN_MAX_CHARS, MAX_MAX_CHARS),
        None => DEFAULT_MAX_CHARS,
    }
}

fn truncate_chars(s: &str, max_chars: usize) -> String {
    if s.chars().count() <= max_chars {
        s.to_string()
    } else {
        s.chars().take(max_chars).collect()
    }
}

fn collapse_ws(s: &str) -> String {
    let normalized = s.replace(['\u{00A0}', '\u{2002}', '\u{2003}', '\u{2009}'], " ");
    let cleaned = normalized.replace('\u{00AD}', "");
    regexes().multi_ws.replace_all(&cleaned, " ").trim().to_string()
}

fn resolve_http_url(raw: Option<&str>, base: Option<&Url>) -> String {
    let trimmed = raw.map(str::trim).unwrap_or("");
    if trimmed.is_empty() {
        return String::new();
    }
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("javascript:")
        || lower.starts_with("data:")
        || lower.starts_with("mailto:")
        || lower.starts_with("tel:")
        || lower.starts_with('#')
    {
        return String::new();
    }
    let parsed = match base {
        Some(b) => b.join(trimmed).or_else(|_| Url::parse(trimmed)),
        None => Url::parse(trimmed),
    };
    match parsed {
        Ok(u) if u.scheme() == "http" || u.scheme() == "https" => u.to_string(),
        _ => String::new(),
    }
}

fn is_always_ignored_tag(tag: &str) -> bool {
    matches!(
        tag,
        "script"
            | "style"
            | "noscript"
            | "template"
            | "svg"
            | "iframe"
            | "object"
            | "embed"
            | "canvas"
            | "head"
    )
}

fn is_chrome_or_control_tag(tag: &str, el: &ElementRef<'_>, strip_chrome: bool) -> bool {
    if is_always_ignored_tag(tag) {
        return true;
    }
    if matches!(tag, "button" | "select" | "option" | "textarea" | "nav" | "aside") {
        return true;
    }
    if el
        .value()
        .attr("aria-hidden")
        .map(|v| v.eq_ignore_ascii_case("true"))
        .unwrap_or(false)
    {
        return true;
    }
    if el.value().attr("hidden").is_some() {
        return true;
    }
    if strip_chrome {
        if matches!(tag, "header" | "footer") {
            return true;
        }
        if let Some(role) = el.value().attr("role") {
            let r = role.trim().to_ascii_lowercase();
            if r == "navigation" || r == "banner" || r == "contentinfo" {
                return true;
            }
        }
    }
    false
}

fn is_block_tag(tag: &str) -> bool {
    matches!(
        tag,
        "p" | "div"
            | "section"
            | "article"
            | "main"
            | "header"
            | "footer"
            | "figure"
            | "figcaption"
            | "pre"
            | "table"
            | "ul"
            | "ol"
            | "blockquote"
            | "hr"
            | "h1"
            | "h2"
            | "h3"
            | "h4"
            | "h5"
            | "h6"
            | "dl"
            | "dt"
            | "dd"
    )
}

fn has_block_descendant(el: ElementRef<'_>) -> bool {
    let mut stack: Vec<ego_tree::NodeRef<'_, Node>> = el.children().collect();
    while let Some(node) = stack.pop() {
        if let Some(child_el) = ElementRef::wrap(node) {
            let tag = child_el.value().name().to_ascii_lowercase();
            if is_block_tag(&tag) {
                return true;
            }
            for c in child_el.children() {
                stack.push(c);
            }
        }
    }
    false
}

fn visible_plain_text_len(el: ElementRef<'_>, strip_chrome: bool) -> usize {
    let mut len = 0usize;
    let mut stack: Vec<ego_tree::NodeRef<'_, Node>> = el.children().collect();
    stack.reverse();
    while let Some(node) = stack.pop() {
        match node.value() {
            Node::Text(t) => {
                for ch in t.text.chars() {
                    if !ch.is_whitespace() {
                        len += 1;
                    }
                }
            }
            Node::Element(_) => {
                if let Some(child_el) = ElementRef::wrap(node) {
                    let tag = child_el.value().name().to_ascii_lowercase();
                    if is_chrome_or_control_tag(&tag, &child_el, strip_chrome) {
                        continue;
                    }
                    let children: Vec<_> = child_el.children().collect();
                    for c in children.into_iter().rev() {
                        stack.push(c);
                    }
                }
            }
            _ => {}
        }
    }
    len
}

fn plain_text_of_element(el: ElementRef<'_>) -> String {
    let mut buf = String::new();
    collect_plain_text(el, &mut buf);
    collapse_ws(&buf)
}

fn collect_plain_text(el: ElementRef<'_>, out: &mut String) {
    for node in el.children() {
        match node.value() {
            Node::Text(t) => out.push_str(&t.text),
            Node::Element(_) => {
                if let Some(child_el) = ElementRef::wrap(node) {
                    let tag = child_el.value().name().to_ascii_lowercase();
                    if is_always_ignored_tag(&tag) {
                        continue;
                    }
                    if tag == "br" {
                        out.push(' ');
                    } else {
                        collect_plain_text(child_el, out);
                    }
                }
            }
            _ => {}
        }
    }
}

struct ExtractedMetadata {
    title: String,
    site_name: String,
    description: String,
    author: String,
    published_at: String,
    image_url: String,
    lang: String,
}

fn extract_metadata(doc: &Html, base_url: Option<&Url>, fallback_host: &str) -> ExtractedMetadata {
    let sels = selectors();

    let lang = doc
        .select(&sels.html)
        .next()
        .and_then(|e| e.value().attr("lang"))
        .map(str::trim)
        .unwrap_or("");

    let mut meta_values: HashMap<String, String> = HashMap::new();
    for m in doc.select(&sels.meta) {
        let v = m.value();
        let key = v
            .attr("property")
            .or_else(|| v.attr("name"))
            .or_else(|| v.attr("itemprop"))
            .map(|s| s.trim().to_ascii_lowercase())
            .unwrap_or_default();
        let content = v.attr("content").map(str::trim).unwrap_or("");
        if !key.is_empty() && !content.is_empty() {
            meta_values.entry(key).or_insert_with(|| collapse_ws(content));
        }
    }

    let title_tag = doc
        .select(&sels.title)
        .next()
        .map(plain_text_of_element)
        .unwrap_or_default();

    let h1_text = doc
        .select(&sels.h1)
        .next()
        .map(plain_text_of_element)
        .unwrap_or_default();

    let pick = |keys: &[&str]| -> String {
        for &k in keys {
            if let Some(val) = meta_values.get(k) {
                if !val.is_empty() {
                    return val.clone();
                }
            }
        }
        String::new()
    };

    let mut title = pick(&["og:title", "twitter:title"]);
    if title.is_empty() {
        title = title_tag;
    }
    if title.is_empty() {
        title = h1_text;
    }
    if title.is_empty() {
        title = fallback_host.to_string();
    }

    let mut site_name = pick(&["og:site_name", "application-name"]);
    if site_name.is_empty() {
        site_name = fallback_host.to_string();
    }

    let description = pick(&["og:description", "description", "twitter:description"]);
    let author = pick(&["author", "article:author", "twitter:creator"]);

    let time_datetime = doc
        .select(&sels.time)
        .next()
        .and_then(|t| t.value().attr("datetime"))
        .map(str::trim)
        .unwrap_or("");
    let mut published_at = pick(&[
        "article:published_time",
        "publishdate",
        "date",
        "og:updated_time",
    ]);
    if published_at.is_empty() && !time_datetime.is_empty() {
        published_at = time_datetime.to_string();
    }

    let raw_image = pick(&["og:image", "twitter:image"]);
    let image_url = resolve_http_url(Some(&raw_image), base_url);

    ExtractedMetadata {
        title: truncate_chars(&title, 200),
        site_name: truncate_chars(&site_name, 100),
        description: truncate_chars(&description, 400),
        author: truncate_chars(&author, 120),
        published_at: truncate_chars(&published_at, 80),
        image_url,
        lang: truncate_chars(lang, 24),
    }
}

fn select_main_root<'a>(doc: &'a Html) -> (ElementRef<'a>, bool) {
    let sels = selectors();
    let scope = doc
        .select(&sels.body)
        .next()
        .unwrap_or_else(|| doc.root_element());

    // 1. Prefer longest <article> meeting minimum readable length
    if let Some((best, len)) = scope
        .select(&sels.article)
        .map(|el| (el, visible_plain_text_len(el, false)))
        .max_by_key(|&(_, len)| len)
    {
        if len >= MIN_MAIN_CONTENT_CHARS {
            return (best, false);
        }
    }

    // 2. Prefer longest <main> or [role="main"]
    if let Some((best, len)) = scope
        .select(&sels.main_or_role)
        .map(|el| (el, visible_plain_text_len(el, false)))
        .max_by_key(|&(_, len)| len)
    {
        if len >= MIN_MAIN_CONTENT_CHARS {
            return (best, false);
        }
    }

    // 3. Prefer container matching known article/markdown class/id hints
    let hint_re = &regexes().content_hint;
    if let Some((best, len)) = scope
        .select(&sels.container)
        .filter(|el| {
            let id = el.value().attr("id").unwrap_or("");
            let cls = el.value().attr("class").unwrap_or("");
            (!id.is_empty() && hint_re.is_match(id)) || (!cls.is_empty() && hint_re.is_match(cls))
        })
        .map(|el| (el, visible_plain_text_len(el, false)))
        .max_by_key(|&(_, len)| len)
    {
        if len >= MIN_MAIN_CONTENT_CHARS {
            return (best, false);
        }
    }

    // 4. Fallback to <body> with chrome (header/footer/nav/aside/banner) stripped
    (scope, true)
}

struct RenderContext<'a> {
    base_url: Option<&'a Url>,
    strip_chrome: bool,
    headings: Vec<String>,
    links: Vec<ParsedWebLink>,
    seen_links: HashSet<String>,
}

impl<'a> RenderContext<'a> {
    fn record_heading(&mut self, text: &str) {
        if !text.is_empty() && self.headings.len() < MAX_HEADINGS {
            self.headings.push(truncate_chars(text, 120));
        }
    }

    fn record_link(&mut self, label: &str, href: &str) {
        if !label.is_empty()
            && !href.is_empty()
            && self.links.len() < MAX_LINKS
            && self.seen_links.insert(href.to_string())
        {
            self.links.push(ParsedWebLink {
                text: truncate_chars(label, 120),
                url: href.to_string(),
            });
        }
    }

    fn render_children_block(&mut self, el: ElementRef<'_>, out: &mut String) {
        for node in el.children() {
            self.render_node(node, out, false);
        }
    }

    fn render_inline_to_string(&mut self, el: ElementRef<'_>) -> String {
        let mut buf = String::new();
        for node in el.children() {
            self.render_node(node, &mut buf, true);
        }
        buf
    }

    fn render_node(&mut self, node: ego_tree::NodeRef<'_, Node>, out: &mut String, inline_only: bool) {
        match node.value() {
            Node::Text(t) => {
                // HTML normal-flow whitespace collapsing (preserves spaces between inline elements
                // while preventing HTML source indentation from becoming Markdown code blocks)
                let mut prev_ws = out.is_empty() || out.ends_with([' ', '\n']);
                for ch in t.text.chars() {
                    if ch == '\u{00AD}' {
                        continue;
                    }
                    if ch.is_whitespace() || matches!(ch, '\u{00A0}' | '\u{2002}' | '\u{2003}' | '\u{2009}') {
                        if !prev_ws {
                            out.push(' ');
                            prev_ws = true;
                        }
                    } else {
                        out.push(ch);
                        prev_ws = false;
                    }
                }
            }
            Node::Element(_) => {
                let Some(el) = ElementRef::wrap(node) else {
                    return;
                };
                let tag = el.value().name().to_ascii_lowercase();
                if is_chrome_or_control_tag(&tag, &el, self.strip_chrome) {
                    return;
                }

                match tag.as_str() {
                    "br" => out.push('\n'),
                    "hr" => {
                        if !inline_only {
                            out.push_str("\n\n---\n\n");
                        }
                    }
                    "img" => {
                        let md = self.render_img(el);
                        if !md.is_empty() {
                            out.push_str(&md);
                        }
                    }
                    "a" => {
                        let md = self.render_link(el);
                        out.push_str(&md);
                    }
                    "code" => {
                        let code = collapse_ws(&extract_raw_text_with_br(el, false));
                        if !code.is_empty() {
                            out.push('`');
                            out.push_str(&code);
                            out.push('`');
                        }
                    }
                    "strong" | "b" => {
                        if !inline_only && has_block_descendant(el) {
                            self.render_children_block(el, out);
                        } else {
                            let inner = self.render_inline_to_string(el);
                            let trimmed = inner.trim();
                            if !trimmed.is_empty() {
                                out.push_str("**");
                                out.push_str(trimmed);
                                out.push_str("**");
                            }
                        }
                    }
                    "em" | "i" => {
                        if !inline_only && has_block_descendant(el) {
                            self.render_children_block(el, out);
                        } else {
                            let inner = self.render_inline_to_string(el);
                            let trimmed = inner.trim();
                            if !trimmed.is_empty() {
                                out.push('*');
                                out.push_str(trimmed);
                                out.push('*');
                            }
                        }
                    }
                    "del" | "s" => {
                        if !inline_only && has_block_descendant(el) {
                            self.render_children_block(el, out);
                        } else {
                            let inner = self.render_inline_to_string(el);
                            let trimmed = inner.trim();
                            if !trimmed.is_empty() {
                                out.push_str("~~");
                                out.push_str(trimmed);
                                out.push_str("~~");
                            }
                        }
                    }
                    "pre" if !inline_only => {
                        let block = render_pre_block(el);
                        if !block.is_empty() {
                            out.push_str("\n\n");
                            out.push_str(&block);
                            out.push_str("\n\n");
                        }
                    }
                    "table" if !inline_only => {
                        let tbl = self.render_table(el);
                        if !tbl.is_empty() {
                            out.push_str("\n\n");
                            out.push_str(&tbl);
                            out.push_str("\n\n");
                        }
                    }
                    "ul" | "ol" if !inline_only => {
                        let list = self.render_list(el, tag == "ol", 0);
                        if !list.is_empty() {
                            out.push_str("\n\n");
                            out.push_str(&list);
                            out.push_str("\n\n");
                        }
                    }
                    "h1" | "h2" | "h3" | "h4" | "h5" | "h6" if !inline_only => {
                        let level = tag.as_bytes()[1].saturating_sub(b'0').clamp(1, 6) as usize;
                        let text = plain_text_of_element(el);
                        if !text.is_empty() {
                            self.record_heading(&text);
                            out.push_str("\n\n");
                            for _ in 0..level {
                                out.push('#');
                            }
                            out.push(' ');
                            out.push_str(&text);
                            out.push_str("\n\n");
                        }
                    }
                    "blockquote" if !inline_only => {
                        let mut inner = String::new();
                        self.render_children_block(el, &mut inner);
                        let quoted_lines: Vec<String> = inner
                            .lines()
                            .map(str::trim)
                            .filter(|l| !l.is_empty())
                            .map(|l| format!("> {l}"))
                            .collect();
                        if !quoted_lines.is_empty() {
                            out.push_str("\n\n");
                            out.push_str(&quoted_lines.join("\n"));
                            out.push_str("\n\n");
                        }
                    }
                    "p" | "div" | "section" | "article" | "main" | "header" | "footer"
                    | "figure" | "figcaption" | "tr" | "dd" | "dt" | "dl"
                        if !inline_only =>
                    {
                        out.push_str("\n\n");
                        self.render_children_block(el, out);
                        out.push_str("\n\n");
                    }
                    _ => {
                        for child in el.children() {
                            self.render_node(child, out, inline_only);
                        }
                    }
                }
            }
            _ => {}
        }
    }

    fn render_img(&self, el: ElementRef<'_>) -> String {
        let v = el.value();
        let width = v.attr("width").and_then(|s| s.trim().parse::<i32>().ok());
        let height = v.attr("height").and_then(|s| s.trim().parse::<i32>().ok());
        if matches!((width, height), (Some(1), Some(1))) || width == Some(0) || height == Some(0) {
            return String::new();
        }
        let candidate = v
            .attr("data-src")
            .filter(|s| !s.trim().is_empty())
            .or_else(|| v.attr("data-original").filter(|s| !s.trim().is_empty()))
            .or_else(|| v.attr("data-actualsrc").filter(|s| !s.trim().is_empty()))
            .or_else(|| v.attr("src"));
        let resolved = resolve_http_url(candidate, self.base_url);
        if resolved.is_empty() {
            return String::new();
        }
        let alt = v
            .attr("alt")
            .unwrap_or("")
            .replace(['[', ']', '\r', '\n'], " ");
        let clean_alt = collapse_ws(&alt);
        format!("![{clean_alt}]({resolved})")
    }

    fn render_link(&mut self, el: ElementRef<'_>) -> String {
        let href = resolve_http_url(el.value().attr("href"), self.base_url);
        let raw_inner = self.render_inline_to_string(el);
        let label = collapse_ws(&raw_inner);
        if href.is_empty() {
            return label;
        }
        if label.is_empty() {
            return String::new();
        }
        self.record_link(&label, &href);
        if label == href {
            return href;
        }
        format!("[{label}]({href})")
    }

    fn render_list(&mut self, list_el: ElementRef<'_>, ordered: bool, depth: usize) -> String {
        let indent = "  ".repeat(depth);
        let mut lines: Vec<String> = Vec::new();
        let mut index = 1usize;

        for child in list_el.children() {
            let Some(li_el) = ElementRef::wrap(child) else {
                continue;
            };
            if !li_el.value().name().eq_ignore_ascii_case("li") {
                continue;
            }
            let mut text_buf = String::new();
            let mut nested_blocks: Vec<String> = Vec::new();

            for li_child in li_el.children() {
                if let Some(sub_el) = ElementRef::wrap(li_child) {
                    let sub_tag = sub_el.value().name().to_ascii_lowercase();
                    if sub_tag == "ul" || sub_tag == "ol" {
                        let rendered = self.render_list(sub_el, sub_tag == "ol", depth + 1);
                        if !rendered.trim().is_empty() {
                            nested_blocks.push(rendered);
                        }
                        continue;
                    }
                }
                self.render_node(li_child, &mut text_buf, true);
            }

            let text = collapse_ws(&text_buf);
            if !text.is_empty() {
                let prefix = if ordered {
                    let p = format!("{index}. ");
                    index += 1;
                    p
                } else {
                    "- ".to_string()
                };
                lines.push(format!("{indent}{prefix}{text}"));
            }
            for nested in nested_blocks {
                lines.push(nested);
            }
        }

        lines.join("\n")
    }

    fn render_table(&mut self, table_el: ElementRef<'_>) -> String {
        let mut rows: Vec<Vec<String>> = Vec::new();
        let mut tr_nodes: Vec<ElementRef<'_>> = Vec::new();
        collect_direct_table_rows(table_el, &mut tr_nodes);

        for tr in tr_nodes {
            let mut cells: Vec<String> = Vec::new();
            for cell_node in tr.children() {
                let Some(cell_el) = ElementRef::wrap(cell_node) else {
                    continue;
                };
                let cname = cell_el.value().name().to_ascii_lowercase();
                if cname != "th" && cname != "td" {
                    continue;
                }
                let raw_cell = self.render_table_cell(cell_el);
                let escaped = collapse_ws(&raw_cell).replace('|', "\\|");
                cells.push(escaped);
            }
            if cells.iter().any(|c| !c.is_empty()) {
                rows.push(cells);
            }
        }

        if rows.is_empty() {
            return String::new();
        }
        let col_count = rows.iter().map(Vec::len).max().unwrap_or(0);
        if col_count == 0 {
            return String::new();
        }

        let pad_row = |row: &[String]| -> String {
            let mut padded = Vec::with_capacity(col_count);
            for i in 0..col_count {
                padded.push(row.get(i).map(String::as_str).unwrap_or(""));
            }
            format!("| {} |", padded.join(" | "))
        };

        let mut lines = Vec::with_capacity(rows.len() + 1);
        lines.push(pad_row(&rows[0]));
        let sep = vec!["---"; col_count].join(" | ");
        lines.push(format!("| {sep} |"));
        for row in rows.iter().skip(1) {
            lines.push(pad_row(row));
        }
        lines.join("\n")
    }

    fn render_table_cell(&mut self, cell_el: ElementRef<'_>) -> String {
        let mut out = String::new();
        for node in cell_el.children() {
            match node.value() {
                Node::Text(t) => out.push_str(&t.text),
                Node::Element(_) => {
                    if let Some(el) = ElementRef::wrap(node) {
                        let tag = el.value().name().to_ascii_lowercase();
                        if is_always_ignored_tag(&tag) {
                            continue;
                        }
                        match tag.as_str() {
                            "br" => out.push(' '),
                            "a" => {
                                let href = resolve_http_url(el.value().attr("href"), self.base_url);
                                let label = plain_text_of_element(el);
                                if !href.is_empty() && !label.is_empty() {
                                    out.push_str(&format!("[{label}]({href})"));
                                } else {
                                    out.push_str(&label);
                                }
                            }
                            "code" => {
                                let code = plain_text_of_element(el);
                                if !code.is_empty() {
                                    out.push('`');
                                    out.push_str(&code);
                                    out.push('`');
                                }
                            }
                            _ => out.push_str(&self.render_table_cell(el)),
                        }
                    }
                }
                _ => {}
            }
        }
        out
    }
}

fn collect_direct_table_rows<'a>(container: ElementRef<'a>, out: &mut Vec<ElementRef<'a>>) {
    for child in container.children() {
        let Some(el) = ElementRef::wrap(child) else {
            continue;
        };
        let tag = el.value().name().to_ascii_lowercase();
        if tag == "tr" {
            out.push(el);
        } else if matches!(tag.as_str(), "thead" | "tbody" | "tfoot") {
            collect_direct_table_rows(el, out);
        }
    }
}

fn extract_raw_text_with_br(el: ElementRef<'_>, preserve_newlines: bool) -> String {
    let mut out = String::new();
    for node in el.children() {
        match node.value() {
            Node::Text(t) => out.push_str(&t.text),
            Node::Element(_) => {
                if let Some(child_el) = ElementRef::wrap(node) {
                    let tag = child_el.value().name().to_ascii_lowercase();
                    if is_always_ignored_tag(&tag) {
                        continue;
                    }
                    if tag == "br" {
                        out.push(if preserve_newlines { '\n' } else { ' ' });
                    } else {
                        out.push_str(&extract_raw_text_with_br(child_el, preserve_newlines));
                    }
                }
            }
            _ => {}
        }
    }
    out
}

fn render_pre_block(pre_el: ElementRef<'_>) -> String {
    let code_el = pre_el.select(&selectors().code).next();
    let code_class = code_el.and_then(|c| c.value().attr("class")).unwrap_or("");
    let pre_class = pre_el.value().attr("class").unwrap_or("");
    let lang_source = format!("{code_class} {pre_class}");
    let lang = regexes()
        .code_lang
        .captures(&lang_source)
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().to_ascii_lowercase())
        .unwrap_or_default();

    let raw_code = match code_el {
        Some(c) => extract_raw_text_with_br(c, true),
        None => extract_raw_text_with_br(pre_el, true),
    };
    let normalized = raw_code.replace("\r\n", "\n");
    let trimmed = normalized.trim_end_matches('\n');
    let fence = if trimmed.contains("```") { "````" } else { "```" };
    format!("{fence}{lang}\n{trimmed}\n{fence}")
}

fn normalize_markdown_spacing(md: &str) -> String {
    let lf = md.replace("\r\n", "\n");
    let no_trail = regexes().trailing_spaces.replace_all(&lf, "\n");
    let collapsed = regexes().multi_newlines.replace_all(&no_trail, "\n\n");
    collapsed.trim().to_string()
}

fn truncate_cleanly_utf16(markdown: &str, max_utf16_units: usize) -> (String, bool) {
    let total_units: usize = markdown.encode_utf16().count();
    if total_units <= max_utf16_units {
        return (markdown.to_string(), false);
    }
    let mut units = 0usize;
    let mut byte_end = 0usize;
    for (idx, ch) in markdown.char_indices() {
        let u = ch.len_utf16();
        if units + u > max_utf16_units {
            break;
        }
        units += u;
        byte_end = idx + ch.len_utf8();
    }
    let slice = &markdown[..byte_end];
    let threshold_bytes = (slice.len() * 7) / 10;
    if let Some(pos) = slice.rfind("\n\n") {
        if pos > threshold_bytes {
            return (slice[..pos].trim_end().to_string(), true);
        }
    }
    if let Some(pos) = slice.rfind('\n') {
        if pos > threshold_bytes {
            return (slice[..pos].trim_end().to_string(), true);
        }
    }
    (slice.trim_end().to_string(), true)
}

fn is_cjk_char(ch: char) -> bool {
    matches!(
        ch as u32,
        0x3400..=0x9FFF | 0xF900..=0xFAFF | 0x3040..=0x30FF | 0xAC00..=0xD7AF
    )
}

pub fn count_readable_words(text: &str) -> u32 {
    if text.is_empty() {
        return 0;
    }
    let mut cjk_count = 0u32;
    let mut non_cjk = String::with_capacity(text.len());
    for ch in text.chars() {
        if is_cjk_char(ch) {
            cjk_count = cjk_count.saturating_add(1);
            non_cjk.push(' ');
        } else {
            non_cjk.push(ch);
        }
    }
    let latin_count = regexes().latin_word.find_iter(&non_cjk).count() as u32;
    cjk_count.saturating_add(latin_count)
}

fn build_excerpt(markdown: &str, fallback_desc: &str) -> String {
    let re = regexes();
    let s1 = re.fence_block.replace_all(markdown, " ");
    let s2 = re.md_image.replace_all(&s1, " ");
    let s3 = re.md_link.replace_all(&s2, "$1");
    let s4 = re.md_heading.replace_all(&s3, "");
    let s5: String = s4
        .chars()
        .map(|c| match c {
            '*' | '_' | '`' | '~' | '>' | '|' => ' ',
            _ => c,
        })
        .collect();
    let plain = collapse_ws(&s5);
    let base = if !plain.is_empty() {
        plain
    } else {
        fallback_desc.trim().to_string()
    };
    if base.is_empty() {
        return String::new();
    }
    if base.chars().count() > 240 {
        let head: String = base.chars().take(239).collect();
        format!("{head}…")
    } else {
        base
    }
}

/// Parses raw HTML using standard WHATWG `html5ever`/`scraper` DOM, isolates main article content,
/// strips navigation/script/chrome noise, and renders clean GFM Markdown + metadata.
pub fn parse_html_document(
    raw_html: &str,
    base_url_str: &str,
    max_chars: Option<usize>,
) -> ParsedHtmlResult {
    let clamped_max = clamp_max_chars(max_chars);
    let parsed_base = Url::parse(base_url_str).ok();
    let fallback_host = parsed_base
        .as_ref()
        .and_then(|u| u.host_str())
        .map(|h| {
            if h.len() > 4 && h[..4].eq_ignore_ascii_case("www.") {
                &h[4..]
            } else {
                h
            }
        })
        .unwrap_or("web");

    let doc = Html::parse_document(raw_html);
    let meta = extract_metadata(&doc, parsed_base.as_ref(), fallback_host);
    let (main_root, strip_chrome) = select_main_root(&doc);

    let mut ctx = RenderContext {
        base_url: parsed_base.as_ref(),
        strip_chrome,
        headings: Vec::new(),
        links: Vec::new(),
        seen_links: HashSet::new(),
    };

    let mut raw_md = String::with_capacity((raw_html.len() / 3).min(65_536));
    ctx.render_children_block(main_root, &mut raw_md);

    let mut markdown = normalize_markdown_spacing(&raw_md);
    if markdown.is_empty() && !meta.description.is_empty() {
        markdown = meta.description.clone();
    }

    let (final_markdown, truncated) = truncate_cleanly_utf16(&markdown, clamped_max);
    let char_count = final_markdown.encode_utf16().count() as u32;
    let word_count = count_readable_words(&final_markdown);
    let reading_minutes = ((word_count + 299) / 300).max(1);
    let excerpt = build_excerpt(&final_markdown, &meta.description);

    ParsedHtmlResult {
        title: meta.title,
        site_name: meta.site_name,
        description: meta.description,
        author: meta.author,
        published_at: meta.published_at,
        image_url: meta.image_url,
        lang: meta.lang,
        excerpt,
        markdown: final_markdown,
        headings: ctx.headings,
        links: ctx.links,
        char_count,
        word_count,
        reading_minutes,
        truncated,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_article_metadata_nested_divs_code_tables_lists_and_lazy_images() {
        let html = r#"<!doctype html>
        <html lang="zh-CN">
        <head>
          <meta content="示例站点" property="og:site_name">
          <meta name="description" content="一篇测试网页解析的文章摘要">
          <meta content="Alice" name="author">
          <meta property="article:published_time" content="2026-12-19T08:00:00Z">
          <meta property="og:image" content="/assets/cover.png">
          <title>Apsis 网页解析指南</title>
          <style>.hidden { display: none; }</style>
          <script>console.log("should be removed")</script>
        </head>
        <body>
          <nav><a href="/home">首页导航</a><a href="/about">关于我们</a></nav>
          <article>
            <div class="wrapper">
              <div class="inner">
                <h1>深入理解网页解析</h1>
                <p>这是一段足够长的正文内容，用于验证文章提取逻辑会正确识别 <strong>article</strong> 标签并在内部存在多层嵌套 div 时完整保留所有后续段落、代码块、表格和图片资源，而不会因为遇到第一个闭合 div 标签就被提前截断。</p>
                <h2>代码示例</h2>
                <pre><code class="language-ts">const greeting = "hello &amp; world";
console.log(greeting);</code></pre>
                <h2>特性对比</h2>
                <table>
                  <thead><tr><th>能力</th><th>状态</th></tr></thead>
                  <tbody>
                    <tr><td>正文提取</td><td>支持 | 完整</td></tr>
                    <tr><td>懒加载图片</td><td>支持</td></tr>
                  </tbody>
                </table>
                <p>参考文档：<a href="/docs/guide">官方指南</a> 与 <a href="javascript:alert(1)">危险脚本</a>。</p>
                <p><img data-src="/images/diagram.webp" alt="架构图"></p>
              </div>
            </div>
            <ul>
              <li>第一项</li>
              <li>第二项
                <ol>
                  <li>子项 A</li>
                  <li>子项 B</li>
                </ol>
              </li>
            </ul>
            <blockquote><p>引用一句话 &mdash; 测试</p></blockquote>
          </article>
          <footer>版权所有 © 2026 噪声页脚</footer>
        </body>
        </html>"#;

        let parsed = parse_html_document(html, "https://example.com/posts/parser-guide", None);
        assert_eq!(parsed.title, "Apsis 网页解析指南");
        assert_eq!(parsed.site_name, "示例站点");
        assert_eq!(parsed.description, "一篇测试网页解析的文章摘要");
        assert_eq!(parsed.author, "Alice");
        assert_eq!(parsed.published_at, "2026-12-19T08:00:00Z");
        assert_eq!(parsed.image_url, "https://example.com/assets/cover.png");
        assert_eq!(parsed.lang, "zh-CN");

        assert!(!parsed.markdown.contains("首页导航"));
        assert!(!parsed.markdown.contains("噪声页脚"));
        assert!(!parsed.markdown.contains("should be removed"));

        assert!(parsed.markdown.contains("# 深入理解网页解析"));
        assert!(parsed.markdown.contains("**article**"));
        assert!(parsed
            .markdown
            .contains("```ts\nconst greeting = \"hello & world\";\nconsole.log(greeting);\n```"));
        assert!(parsed.markdown.contains("| 能力 | 状态 |"));
        assert!(parsed.markdown.contains("| 正文提取 | 支持 \\| 完整 |"));
        assert!(parsed
            .markdown
            .contains("[官方指南](https://example.com/docs/guide)"));
        assert!(!parsed.markdown.contains("javascript:alert"));
        assert!(parsed
            .markdown
            .contains("![架构图](https://example.com/images/diagram.webp)"));
        assert!(parsed.markdown.contains("- 第一项"));
        assert!(parsed.markdown.contains("1. 子项 A"));
        assert!(parsed.markdown.contains("> 引用一句话 — 测试"));
        assert_eq!(
            parsed.headings,
            vec!["深入理解网页解析", "代码示例", "特性对比"]
        );
        assert_eq!(
            parsed.links,
            vec![ParsedWebLink {
                text: "官方指南".to_string(),
                url: "https://example.com/docs/guide".to_string()
            }]
        );
        assert!(parsed.word_count > 50);
        assert!(!parsed.truncated);
    }

    #[test]
    fn handles_malformed_unclosed_html_and_truncates_at_utf16_limit() {
        let broken_html = r#"<html><head><title>残缺HTML测试</title></head><body>
            <header>顶部广告栏</header>
            <div class="markdown-body">
              <h1>未闭合标签容错</h1>
              <p>第一段正文没有闭合标签，同时包含 <b>加粗<i>斜体</b> 交错嵌套以及 &rarr; 实体。
              <p>第二段继续补充足够字数以便命中正文启发式容器，确保 html5ever 自动修复 DOM 树后能够稳定抽取全部段落与表格，而不像正则解析那样截断或乱序。
              <table><tr><th>列A<th>列B<tr><td>值1<td>值2</table>
            </div>
            <footer>底部导航栏</footer>"#;

        let parsed = parse_html_document(broken_html, "https://docs.example.org/test", None);
        assert_eq!(parsed.title, "残缺HTML测试");
        assert!(parsed.markdown.contains("# 未闭合标签容错"));
        assert!(parsed.markdown.contains("→ 实体"));
        assert!(parsed.markdown.contains("稳定抽取全部段落"));
        assert!(
            parsed.markdown.contains("| 列A | 列B |"),
            "unexpected markdown:\n{}",
            parsed.markdown
        );
        assert!(parsed.markdown.contains("| 值1 | 值2 |"));
        assert!(!parsed.markdown.contains("顶部广告栏"));
        assert!(!parsed.markdown.contains("底部导航栏"));

        // Truncation check matching JS UTF-16 charCount
        let long_para = format!("<p>{}</p>", "这是一段重复的正文句子。".repeat(180));
        let long_html = format!(
            "<html><head><title>长文</title></head><body><article>{long_para}\n\n{long_para}</article></body></html>"
        );
        let trunc = parse_html_document(&long_html, "https://example.com/long", Some(1200));
        assert!(trunc.truncated);
        assert!(trunc.char_count <= 1200);
        assert!(trunc.reading_minutes >= 1);
    }
}
