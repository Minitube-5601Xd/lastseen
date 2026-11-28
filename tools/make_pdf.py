# Genera el PDF de «El último registro» a partir de src/main/resources/lore/el-ultimo-registro.txt.
# Las fotos salen de PhotoArt (java tools/RenderPhotos.java -> /home/claude/photos/*@4x.png). Ajusta las rutas si lo mueves.
# -*- coding: utf-8 -*-
import re, html, sys
from reportlab.lib.pagesizes import A5
from reportlab.lib.units import mm
from reportlab.lib import colors
from reportlab.lib.enums import TA_JUSTIFY, TA_CENTER, TA_LEFT
from reportlab.lib.styles import ParagraphStyle
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import (BaseDocTemplate, PageTemplate, Frame, Paragraph, Spacer, PageBreak, Image,
                                KeepTogether, Table, TableStyle, CondPageBreak, NextPageTemplate)
from reportlab.platypus.tableofcontents import TableOfContents

D = '/usr/share/fonts/truetype/dejavu/'
pdfmetrics.registerFont(TTFont('Serif', D + 'DejaVuSerif.ttf'))
pdfmetrics.registerFont(TTFont('Serif-B', D + 'DejaVuSerif-Bold.ttf'))
pdfmetrics.registerFont(TTFont('Serif-I', D + 'DejaVuSerif-Italic.ttf'))
pdfmetrics.registerFont(TTFont('Serif-BI', D + 'DejaVuSerif-BoldItalic.ttf'))
pdfmetrics.registerFont(TTFont('Mono', D + 'DejaVuSansMono.ttf'))
pdfmetrics.registerFont(TTFont('Sans', D + 'DejaVuSans.ttf'))
from reportlab.pdfbase.pdfmetrics import registerFontFamily
registerFontFamily('Serif', normal='Serif', bold='Serif-B', italic='Serif-I', boldItalic='Serif-BI')

CAST = {'{ABEL}': 'ABEL', '{periodico}': 'Canarias7', '{proo}': 'THEPROOFERIA', '{juanma}': 'Juan Manuel', '{abel}': 'Abel', '{dani}': 'DaniRivSR',
        '{helper}': 'Devercly', '{joker}': 'Britowi'}
PHOTOS = {
 'captura-0811': ('2016-11-08_18.41.22.png', 'La casa de THEPROOFERIA desde el camino. Al fondo, entre los árboles, una figura alta.'),
 'camara-1911': ('DSC_0119.JPG', 'La entrada, con flash. Al fondo, a una altura que no encaja, dos puntos claros.'),
 'segunda-entrada': ('20-11-2016', 'Una abertura entre vegetación y roca. No se distingue el interior. En el reverso: «Volvió conmigo.»'),
 'epilogo-2026': ('2026-11-26_23.58.07.png', 'El camino entre las dos casas. En el borde del bosque, la figura.'),
}
INK = colors.HexColor('#1b1b1b'); RED = colors.HexColor('#6e1010'); GREY = colors.HexColor('#5a5a5a')

def fill(s):
    for k, v in CAST.items(): s = s.replace(k, v)
    return s

# ---- parse (mismas reglas que Novel.java) ----
lines = open(sys.argv[1] if len(sys.argv) > 1 else 'src/main/resources/lore/el-ultimo-registro.txt', encoding='utf8').read().split('\n')
title = subtitle = tagline = ''
chapters = []; part = sub = ''; numbered = False; num = 0; cur = None
def flush():
    global cur
    if cur and (cur['title'] is not None or cur['blocks']):
        first = not chapters or chapters[-1]['part'] != cur['part']
        cur['first'] = first
        if cur['title'] is None: cur['title'] = cur['sub']
        chapters.append(cur)
    cur = None
for raw in lines:
    l = raw.strip()
    if not l or l.startswith('#!'): continue
    l = fill(l)
    if l.startswith('@ '):
        t = l[2:].split('|', 1); title = t[0].strip(); subtitle = t[1].strip(); continue
    if l.startswith('## '):
        p_, s_ = (cur['part'], cur['sub']) if cur else (part, sub)
        flush()
        n = 0
        if numbered: num += 1; n = num
        cur = {'part': part, 'sub': sub, 'num': n, 'title': l[3:].strip(), 'blocks': []}; continue
    if l.startswith('# '):
        flush()
        t = l[2:].split('|', 1); part = t[0].strip(); sub = t[1].strip() if len(t) > 1 else ''
        numbered = part.upper().startswith('PARTE')
        cur = {'part': part, 'sub': sub, 'num': 0, 'title': None, 'blocks': []}; continue
    if cur is None: tagline = (tagline + ' ' + l).strip(); continue
    if l == '---': cur['blocks'].append(('BREAK', ''))
    elif l.startswith('>chat '): cur['blocks'].append(('CHAT', l[6:].strip()))
    elif l.startswith('>msg '): cur['blocks'].append(('MSG', l[5:].strip()))
    elif l.startswith('>tel '): cur['blocks'].append(('CALL', l[5:].strip()))
    elif l == '>': cur['blocks'].append(('QUOTE', ''))
    elif l.startswith('> '): cur['blocks'].append(('QUOTE', l[2:]))
    elif l.startswith('~ '): cur['blocks'].append(('SUB', l[2:]))
    elif l.startswith('[foto:'): cur['blocks'].append(('PHOTO', l[6:-1]))
    else: cur['blocks'].append(('PARA', l))
flush()

# ---- estilos ----
body = ParagraphStyle('body', fontName='Serif', fontSize=9.6, leading=13.6, alignment=TA_JUSTIFY, textColor=INK, firstLineIndent=12, spaceAfter=1.5)
bodyNo = ParagraphStyle('bodyNo', parent=body, firstLineIndent=0)
dialog = ParagraphStyle('dialog', parent=body, firstLineIndent=12)
quote = ParagraphStyle('quote', fontName='Mono', fontSize=8.2, leading=11.4, leftIndent=16, textColor=colors.HexColor('#24324a'))
subst = ParagraphStyle('subst', fontName='Serif-I', fontSize=8.6, leading=11.5, textColor=GREY, spaceAfter=6)
h_part = ParagraphStyle('hpart', fontName='Serif-B', fontSize=11, leading=14, alignment=TA_CENTER, textColor=RED, spaceBefore=90)
h_partsub = ParagraphStyle('hpartsub', fontName='Serif-I', fontSize=16, leading=21, alignment=TA_CENTER, textColor=INK, spaceBefore=6, spaceAfter=10)
h_ch = ParagraphStyle('hch', fontName='Serif-B', fontSize=13, leading=17, textColor=INK, spaceBefore=14, spaceAfter=10)
h_doc = ParagraphStyle('hdoc', fontName='Serif-B', fontSize=10.5, leading=14, textColor=RED, spaceBefore=12, spaceAfter=2)
center = ParagraphStyle('center', fontName='Serif', fontSize=9.5, leading=13, alignment=TA_CENTER, textColor=GREY)
caption = ParagraphStyle('cap', fontName='Serif-I', fontSize=7.8, leading=10, alignment=TA_CENTER, textColor=GREY, spaceAfter=8)
chatst = ParagraphStyle('chat', fontName='Mono', fontSize=7.8, leading=10.4, textColor=colors.HexColor('#e8e8e8'))
msgst = ParagraphStyle('msg', fontName='Sans', fontSize=8.2, leading=10.8, textColor=INK)
callst = ParagraphStyle('call', fontName='Serif', fontSize=8.8, leading=12, textColor=INK)
callnote = ParagraphStyle('callnote', fontName='Serif-I', fontSize=8.2, leading=11, textColor=GREY)
label = ParagraphStyle('label', fontName='Sans', fontSize=6.4, leading=8, textColor=GREY, spaceAfter=2)
pagebreak = ParagraphStyle('pb', fontName='Serif', fontSize=7, leading=7, leftIndent=16, textColor=GREY)
small = ParagraphStyle('small', fontName='Sans', fontSize=7.4, leading=10, textColor=INK)

def esc(s): return html.escape(s, quote=False)

class Doc(BaseDocTemplate):
    def afterFlowable(self, f):
        if getattr(f, '_toc', None):
            lvl, txt = f._toc
            key = 'k%d' % id(f)
            self.canv.bookmarkPage(key)
            self.canv.addOutlineEntry(txt, key, level=lvl, closed=lvl > 0)
            self.notify('TOCEntry', (lvl, txt, self.page, key))

W, H = A5
def page_deco(c, d):
    c.saveState()
    c.setFont('Serif', 7.5); c.setFillColor(GREY)
    c.drawCentredString(W / 2, 11 * mm, str(d.page))
    c.drawCentredString(W / 2, H - 10 * mm, 'LASTSEEN · El último registro')
    c.restoreState()
def cover_deco(c, d):
    c.saveState(); c.setFillColor(colors.HexColor('#0c0c0e')); c.rect(0, 0, W, H, fill=1, stroke=0); c.restoreState()

OUT = sys.argv[2] if len(sys.argv) > 2 else 'LASTSEEN - El ultimo registro.pdf'
PHOTODIR = sys.argv[3] if len(sys.argv) > 3 else 'photos'
doc = Doc(OUT, pagesize=A5, leftMargin=17*mm, rightMargin=17*mm,
          topMargin=17*mm, bottomMargin=18*mm, title='LASTSEEN — El último registro', author='LASTSEEN (ficción)',
          subject='Novela canónica de LASTSEEN 1.4.3')
fr = Frame(doc.leftMargin, doc.bottomMargin, doc.width, doc.height, id='f')
doc.addPageTemplates([PageTemplate('cover', [fr], onPage=cover_deco), PageTemplate('plain', [fr]), PageTemplate('main', [fr], onPage=page_deco)])

S = []
white = lambda st: ParagraphStyle(st.name + 'w', parent=st, textColor=colors.HexColor('#e8e2d6'))
S.append(Spacer(1, 18*mm))
S.append(Paragraph('LASTSEEN', ParagraphStyle('ct', fontName='Serif-B', fontSize=34, leading=40, alignment=TA_CENTER, textColor=colors.HexColor('#e8e2d6'))))
S.append(Spacer(1, 4*mm))
S.append(Paragraph('EL ÚLTIMO REGISTRO', ParagraphStyle('cs', fontName='Serif', fontSize=13, leading=17, alignment=TA_CENTER, textColor=colors.HexColor('#b03030'))))
S.append(Spacer(1, 14*mm))
S.append(Image(PHOTODIR + '/epilogo-2026@4x.png', width=62*mm, height=62*mm))
S.append(Spacer(1, 12*mm))
S.append(Paragraph(esc(tagline), ParagraphStyle('ctag', fontName='Serif-I', fontSize=9.5, leading=13, alignment=TA_CENTER, textColor=colors.HexColor('#bdb6aa'))))
S.append(Spacer(1, 10*mm))
S.append(Paragraph('Texto canónico de LASTSEEN 1.4.4 · coincide con el libro del juego (/lastseen story)', ParagraphStyle('cf', fontName='Serif', fontSize=7, leading=9, alignment=TA_CENTER, textColor=colors.HexColor('#7d776c'))))
S.append(NextPageTemplate('plain')); S.append(PageBreak())
# créditos/aviso
S.append(Spacer(1, 70*mm))
for t in ['LASTSEEN · El último registro', 'Novela canónica del plugin LASTSEEN para Paper.',
          'Ampliación de «El último registro» (LASTSEEN V3).', '',
          'Esta es una obra de ficción. Abel, la desaparición, «la otra abertura» de la mina, las llamadas, el recorte y todos los documentos son inventados; Canarias7 nunca publicó esa noticia. Valsequillo de Gran Canaria, La Barrera, el Barranco de San Miguel, el Barranquillo de las Hoyas y la mina de agua de Los Llanetes existen; lo que esta historia cuenta que pasó allí no pasó. Las minas de agua son privadas y peligrosas: nadie debería entrar en ellas. Las tibicenas pertenecen al imaginario tradicional de Canarias; la criatura de esta historia es una invención que toma prestado ese nombre. El periódico citado es inventado.',
          'Los nombres de usuario forman parte del reparto, con el consentimiento de sus dueños.']:
    S.append(Paragraph(esc(t) if t else '&nbsp;', ParagraphStyle('leg', fontName='Serif', fontSize=7.6, leading=10.5, alignment=TA_CENTER, textColor=GREY, spaceAfter=4)))
S.append(PageBreak())
# índice
S.append(Paragraph('Índice', ParagraphStyle('ti', fontName='Serif-B', fontSize=15, leading=19, spaceAfter=12, textColor=INK)))
toc = TableOfContents()
toc.levelStyles = [ParagraphStyle('t0', fontName='Serif-B', fontSize=8.6, leading=11.5, spaceBefore=5, textColor=RED),
                   ParagraphStyle('t1', fontName='Serif', fontSize=8.2, leading=10.6, leftIndent=12, textColor=INK)]
toc.dotsMinLevel = 0
S.append(toc)
S.append(NextPageTemplate('main')); S.append(PageBreak())

def heading(text, style, lvl, tocText):
    p = Paragraph(text, style); p._toc = (lvl, tocText); return p

def photo(key):
    t, cap = PHOTOS[key]
    img = Image(PHOTODIR + '/%s@4x.png' % key, width=58*mm, height=58*mm)
    tb = Table([[img]], style=TableStyle([('BOX', (0,0), (-1,-1), 0.6, GREY), ('LEFTPADDING',(0,0),(-1,-1),3),
                                           ('RIGHTPADDING',(0,0),(-1,-1),3),('TOPPADDING',(0,0),(-1,-1),3),('BOTTOMPADDING',(0,0),(-1,-1),3)]))
    return KeepTogether([Spacer(1, 6), tb, Spacer(1, 3), Paragraph('<b>%s</b> — %s' % (esc(t), esc(cap)), caption)])

in_docs = False
for i, c in enumerate(chapters):
    docs = c['part'].startswith('ARCHIVO')
    app = c['part'] in ('APÉNDICE',)
    if c['first']:
        if i > 0: S.append(PageBreak())
        S.append(heading(esc(c['part']), h_part, 0, c['part'] + (' — ' + c['sub'] if c['sub'] else '')))
        if c['sub']: S.append(Paragraph(esc(c['sub']), h_partsub))
        S.append(Paragraph('· · ·', center))
        if c['title'] != c['sub']:
            S.append(PageBreak())
    if c['title'] != c['sub'] or not c['first']:
        head = (str(c['num']) + '. ' if c['num'] else '') + c['title']
        if docs or app:
            S.append(CondPageBreak(40*mm))
            S.append(heading(esc(head), h_doc, 1, head))
        else:
            S.append(CondPageBreak(60*mm))
            S.append(heading(esc(head), h_ch, 1, head))
    prev = None; firstPara = True
    group = []   # líneas seguidas de chat / mensajes / llamada: se dibujan juntas
    def flush_group():
        global group
        if not group: return
        kind = group[0][0]
        S.append(Spacer(1, 4))
        rows = []
        for _, t in group:
            if kind == 'CHAT':
                e = t.find(']')
                who, said = (t[1:e], t[e+1:].strip()) if t.startswith('[') and e > 0 else ('', t)
                rows.append([Paragraph('<font color="#7fd17f">&lt;%s&gt;</font> %s' % (esc(who), esc(said)), chatst)])
            elif kind == 'MSG':
                who, _, said = t.partition('|')
                rows.append([Paragraph('<b><font color="#5b3f8c">%s</font></b><br/>%s' % (esc(who.strip()), esc(said.strip())), msgst)])
            else:
                who, bar, said = t.partition('|')
                if not bar: rows.append([Paragraph('<i>%s</i>' % esc(t), callnote)])
                elif not who.strip(): rows.append([Paragraph('<i>%s</i>' % esc(said.strip()), callnote)])
                else: rows.append([Paragraph('<font name="Sans" size="7" color="#2c5d6e">%s</font>&nbsp;&nbsp;%s' % (esc(who.strip().upper()), esc(said.strip())), callst)])
        if kind == 'CHAT':
            tb = Table(rows, colWidths=[doc.width - 16])
            tb.setStyle(TableStyle([('BACKGROUND', (0,0), (-1,-1), colors.HexColor('#2b2b2b')), ('LEFTPADDING',(0,0),(-1,-1),6),
                                    ('TOPPADDING',(0,0),(-1,-1),1.2), ('BOTTOMPADDING',(0,0),(-1,-1),1.2)]))
            S.append(Paragraph('chat del servidor', label)); S.append(tb)
        elif kind == 'MSG':
            for r in rows:
                tb = Table([r], colWidths=[doc.width * 0.72])
                tb.setStyle(TableStyle([('BACKGROUND', (0,0), (-1,-1), colors.HexColor('#efeaf6')), ('LEFTPADDING',(0,0),(-1,-1),6),
                                        ('RIGHTPADDING',(0,0),(-1,-1),6), ('TOPPADDING',(0,0),(-1,-1),3), ('BOTTOMPADDING',(0,0),(-1,-1),3)]))
                tb.hAlign = 'LEFT'
                S.append(tb); S.append(Spacer(1, 2.5))
        else:
            tb = Table(rows, colWidths=[doc.width - 16])
            tb.setStyle(TableStyle([('LINEBEFORE', (0,0), (0,-1), 1.6, colors.HexColor('#2c5d6e')), ('LEFTPADDING',(0,0),(-1,-1),8),
                                    ('TOPPADDING',(0,0),(-1,-1),1), ('BOTTOMPADDING',(0,0),(-1,-1),1)]))
            S.append(Paragraph('llamada · transcripción', label)); S.append(tb)
        S.append(Spacer(1, 5))
        group = []
    for k, t in c['blocks']:
        if k == 'QUOTE' and t.startswith('@'): continue          # marcas de etapa (solo para el juego)
        if group and k != group[0][0]: flush_group()
        if k in ('CHAT', 'MSG', 'CALL'):
            group.append((k, t)); prev = k; continue
        if prev == 'QUOTE' and k != 'QUOTE': S.append(Spacer(1, 4))
        if k == 'PARA':
            st = bodyNo if (firstPara or prev in ('QUOTE','BREAK','PHOTO','SUB','CHAT','MSG','CALL')) else body
            S.append(Paragraph(esc(t), st)); firstPara = False
        elif k == 'QUOTE':
            if prev != 'QUOTE': S.append(Spacer(1, 3))
            if t == '//': S.append(Paragraph('·', pagebreak))
            else: S.append(Paragraph(re.sub(r'~~(.+?)~~', r'<strike>\1</strike>', esc(t)) if t else '&nbsp;', quote))
        elif k == 'SUB': S.append(Paragraph(esc(t), subst))
        elif k == 'BREAK': S.append(Spacer(1, 4)); S.append(Paragraph('· · ·', center)); S.append(Spacer(1, 4))
        elif k == 'PHOTO': S.append(photo(t))
        prev = k
    flush_group()
    S.append(Spacer(1, 4))

doc.multiBuild(S)
print('ok')
