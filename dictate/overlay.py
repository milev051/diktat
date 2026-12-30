"""Okviri diktata: prepis uzivo (`LivePanel`) i mala kartica stanja (`Overlay`).

Od 1.115 oba izgledaju kao kartice Agent Deska: ista tamna
povrsina (od 1.126 neprovidna 85 %), tanka ivica, squircle uglovi. Stanje se vidi po boji ivice i teksta:

    snima      zeleno     obradjuje / kasni   zuto     greska   crveno

Panel je `NSWindowStyleMaskNonactivatingPanel` i nikad ne preuzima fokus —
to je bitno jer se prepoznat tekst na kraju lepi u aplikaciju koja je bila
aktivna pre diktata.

Dve stvari koje nisu ocigledne:

  * Okvir labele mora da bude siri od izmerene sirine teksta. `sizeWithAttributes_`
    zaokruzuje nanize, a `NSLineBreakByTruncatingHead` onda odsece POCETAK i
    zalepi "…" — pa "snimam" postane "…imam".

  * Pozadina su dva `CAShapeLayer`-a, ne `NSVisualEffectView`: staklo i
    zamucenje je korisnik odbio, a blagu providnost podloge trazio (1.126).
    Ivica je prsten, da se ne vidi kroz podlogu; tekst i ivica su neprovidni.

Svi metodi se smeju zvati SAMO sa glavne niti (rumps Timer je na njoj).
"""

import math

import AppKit
import objc
import Quartz
from Foundation import NSMakeRect

# Boje i uglovi iz Agent Deska (public/style.css, tamna tema, decembar 2026).
POVRSINA = (0x17 / 255, 0x17 / 255, 0x17 / 255)          # .files-card
IVICA = (0x3A / 255, 0x3A / 255, 0x3A / 255)             # .files-card
TEKST = (0xF2 / 255, 0xF2 / 255, 0xF2 / 255)             # tekst poruke
# Svetlije od Agent Deska (999999): preko providne podloge mora 4,5:1.
PRIGUSENO = (0xC4 / 255, 0xC4 / 255, 0xC4 / 255)
ZUTO = (0xF4 / 255, 0xC7 / 255, 0x5B / 255)              # radi / kasni
ZUTA_POVRSINA = (0x38 / 255, 0x31 / 255, 0x21 / 255)     # zuta 15 % preko povrsine
ZELENO = (0x98 / 255, 0xCF / 255, 0xA6 / 255)
CRVENO = (0xFF / 255, 0x7B / 255, 0x72 / 255)
CRVENA_POVRSINA = (0x48 / 255, 0x29 / 255, 0x2E / 255)   # --voice-error-fill
CRVEN_TEKST = (0xFF / 255, 0xD0 / 255, 0xCD / 255)       # --voice-error-text
# CSS `corner-shape: squircle` od 24 px (--r-polje): ista superelipsa
# |x|^4 + |y|^4 = 1 kao `Squircle` u android/.../Kartica.kt.
UGAO = 24.0
NEPROVIDNOST = 0.85      # samo podloga

HEIGHT = 36.0
PAD_X = 16.0
MIN_WIDTH = 74.0
MAX_WIDTH = 640.0
SLACK = 10.0             # celija NSTextField-a trazi 8 pt vise od izmerenog teksta
RING_WIDTH = 2.0         # zuti prsten kad se nesto obradjuje u pozadini
MONO_TEMPLATE = "99s left"   # najsiri sadrzaj tajmera; po njemu je fiksna sirina

BOTTOM_MARGIN = 150      # za position="bottom"
EDGE_MARGIN = 12         # za position="top-right"

# stanje -> (povrsina, ivica i tekst)
STATES = {
    "recording": (POVRSINA, ZELENO),
    "processing": (POVRSINA, ZUTO),
    "error": (CRVENA_POVRSINA, CRVEN_TEKST),
    "done": (POVRSINA, ZELENO),
}
STATES["thinking"] = STATES["processing"]


def _cgcolor(rgb, neprovidnost=1.0):
    # sRGB kao na vebu; „Generic RGB” bi iste brojeve prikazao svetlije.
    return Quartz.CGColorCreateSRGB(rgb[0], rgb[1], rgb[2], neprovidnost)


def _nscolor(rgb):
    return AppKit.NSColor.colorWithSRGBRed_green_blue_alpha_(rgb[0], rgb[1], rgb[2], 1.0)


def _squircle(putanja, x, y, w, h, ugao, koraka=16):
    r = max(0.0, min(ugao, w / 2, h / 2))
    centri = ((x + w - r, y + r), (x + w - r, y + h - r), (x + r, y + h - r), (x + r, y + r))
    prva = True
    for u, (cx, cy) in enumerate(centri):
        for k in range(koraka + 1):
            t = math.pi / 2 * (u - 1 + k / koraka)
            c, s = math.cos(t), math.sin(t)
            tx = cx + r * math.copysign(math.sqrt(abs(c)), c)
            ty = cy + r * math.copysign(math.sqrt(abs(s)), s)
            (Quartz.CGPathMoveToPoint if prva else Quartz.CGPathAddLineToPoint)(putanja, None, tx, ty)
            prva = False
    Quartz.CGPathCloseSubpath(putanja)


class _Kartica:
    """Podloga oba okvira: squircle uglovi, blago providna povrsina, tanka ivica."""

    def __init__(self, frame):
        self.pogled = AppKit.NSView.alloc().initWithFrame_(frame)
        self.pogled.setWantsLayer_(True)
        self._povrsina = Quartz.CAShapeLayer.layer()
        self._ivica = Quartz.CAShapeLayer.layer()
        self._ivica.setFillRule_(Quartz.kCAFillRuleEvenOdd)
        ekran = AppKit.NSScreen.mainScreen()
        for sloj in (self._povrsina, self._ivica):
            sloj.setContentsScale_(ekran.backingScaleFactor() if ekran else 2.0)
            self.pogled.layer().addSublayer_(sloj)
        self.oboji(POVRSINA, IVICA, 1.0)

    def oboji(self, povrsina, ivica, debljina):
        self._debljina = debljina
        self._bez_animacije(lambda: (
            self._povrsina.setFillColor_(_cgcolor(povrsina, NEPROVIDNOST)),
            self._ivica.setFillColor_(_cgcolor(ivica))))
        self._smesti()

    def velicina(self, width, height):
        self.pogled.setFrame_(NSMakeRect(0, 0, width, height))
        self._smesti()

    @staticmethod
    def _bez_animacije(posao):
        # Sloj koji nije sloj pogleda svaku promenu inace animira 0,25 s.
        Quartz.CATransaction.begin()
        Quartz.CATransaction.setDisableActions_(True)
        posao()
        Quartz.CATransaction.commit()

    def _smesti(self):
        v = self.pogled.bounds().size
        d = self._debljina
        unutra = Quartz.CGPathCreateMutable()
        _squircle(unutra, d, d, v.width - 2 * d, v.height - 2 * d, UGAO - d)
        prsten = Quartz.CGPathCreateMutable()
        _squircle(prsten, 0, 0, v.width, v.height, UGAO)
        Quartz.CGPathAddPath(prsten, None, unutra)
        self._bez_animacije(lambda: (self._povrsina.setPath_(unutra), self._ivica.setPath_(prsten)))


class Overlay:
    def __init__(self, position="bottom"):
        self.position = position if position in ("bottom", "top-right") else "bottom"
        self._panel = None
        self._pill = None
        self._label = None
        self._visible = False
        self._state = "recording"
        self._fixed_mono_w = None
        self._busy = False
        self._mono_font = AppKit.NSFont.monospacedSystemFontOfSize_weight_(
            14, AppKit.NSFontWeightSemibold
        )
        self._text_font = AppKit.NSFont.systemFontOfSize_weight_(
            14, AppKit.NSFontWeightMedium
        )

    # ------------------------------------------------------------------

    def _build(self):
        if self._panel is not None:
            return

        style = (
            AppKit.NSWindowStyleMaskBorderless
            | AppKit.NSWindowStyleMaskNonactivatingPanel
        )
        panel = AppKit.NSPanel.alloc().initWithContentRect_styleMask_backing_defer_(
            NSMakeRect(0, 0, MIN_WIDTH, HEIGHT),
            style,
            AppKit.NSBackingStoreBuffered,
            False,
        )
        panel.setLevel_(AppKit.NSScreenSaverWindowLevel)
        panel.setOpaque_(False)
        panel.setBackgroundColor_(AppKit.NSColor.clearColor())
        panel.setHasShadow_(False)      # senka pravi siv pojas oko ivice (1.102)
        panel.setIgnoresMouseEvents_(True)
        panel.setReleasedWhenClosed_(False)
        panel.setHidesOnDeactivate_(False)
        panel.setBecomesKeyOnlyIfNeeded_(True)
        panel.setCollectionBehavior_(
            AppKit.NSWindowCollectionBehaviorCanJoinAllSpaces
            | AppKit.NSWindowCollectionBehaviorFullScreenAuxiliary
            | AppKit.NSWindowCollectionBehaviorStationary
            | AppKit.NSWindowCollectionBehaviorIgnoresCycle
        )

        pill = _Kartica(NSMakeRect(0, 0, MIN_WIDTH, HEIGHT))
        panel.setContentView_(pill.pogled)

        label = AppKit.NSTextField.alloc().initWithFrame_(
            NSMakeRect(PAD_X, 0, MIN_WIDTH - PAD_X * 2, HEIGHT)
        )
        label.setBezeled_(False)
        label.setDrawsBackground_(False)
        label.setEditable_(False)
        label.setSelectable_(False)
        label.setFont_(self._mono_font)
        label.setTextColor_(_nscolor(STATES["recording"][1]))
        label.setAlignment_(AppKit.NSTextAlignmentCenter)
        label.setLineBreakMode_(AppKit.NSLineBreakByTruncatingHead)
        label.setUsesSingleLineMode_(True)
        label.setMaximumNumberOfLines_(1)
        label.setStringValue_("")
        pill.pogled.addSubview_(label)

        self._panel = panel
        self._pill = pill
        self._label = label

    # ------------------------------------------------------------------

    def _measure(self, text, font) -> float:
        attrs = {AppKit.NSFontAttributeName: font}
        return AppKit.NSString.stringWithString_(text or " ").sizeWithAttributes_(
            attrs
        ).width

    def _origin(self, width):
        screen = AppKit.NSScreen.mainScreen()
        if screen is None:
            return None
        v = screen.visibleFrame()
        if self.position == "top-right":
            # visibleFrame vec iskljucuje menu bar, pa je ovo tacno ispod njega.
            return (
                v.origin.x + v.size.width - width - EDGE_MARGIN,
                v.origin.y + v.size.height - HEIGHT - EDGE_MARGIN,
            )
        return (
            v.origin.x + (v.size.width - width) / 2,
            v.origin.y + BOTTOM_MARGIN,
        )

    def _mono_width(self) -> float:
        """Fiksna sirina za tajmer.

        Sadrzaj je uvek nekoliko cifara, pa nema razloga da se pilula siri i
        skuplja — meri se jednom po najsirem mogucem tekstu i tu ostaje.
        """
        if self._fixed_mono_w is None:
            self._fixed_mono_w = (
                math.ceil(self._measure(MONO_TEMPLATE, self._mono_font)) + SLACK
            )
        return self._fixed_mono_w

    def _layout(self, text, mono):
        font = self._mono_font if mono else self._text_font
        if self._label.font() is not font:
            self._label.setFont_(font)

        if mono:
            text_w = self._mono_width()
        else:
            text_w = math.ceil(self._measure(text, font)) + SLACK
        width = min(MAX_WIDTH, max(MIN_WIDTH, text_w + PAD_X * 2))

        line_h = font.ascender() - font.descender()
        self._label.setFrame_(
            NSMakeRect(PAD_X, (HEIGHT - line_h) / 2, width - PAD_X * 2, line_h)
        )

        origin = self._origin(width)
        if origin is None:
            return
        x, y = origin
        current = self._panel.frame()
        if abs(current.size.width - width) > 0.5 or abs(current.origin.x - x) > 0.5:
            self._panel.setFrame_display_(NSMakeRect(x, y, width, HEIGHT), True)
            self._pill.velicina(width, HEIGHT)

    # ------------------------------------------------------------------

    def show(self, text="", mono=True):
        self._build()
        self._label.setStringValue_(text)
        self._layout(text, mono)
        self._panel.orderFrontRegardless()
        self._visible = True

    def set_text(self, text: str, mono=True):
        if self._label is None or not self._visible:
            return
        if self._label.stringValue() != text:
            self._label.setStringValue_(text)
            self._layout(text, mono)

    def set_state(self, state):
        if self._pill is None or state == self._state:
            return
        self._state = state
        self._label.setTextColor_(_nscolor(STATES.get(state, STATES["recording"])[1]))
        self._osvezi()

    def _osvezi(self):
        povrsina, boja = STATES.get(self._state, STATES["recording"])
        ivica = ZUTO if self._busy else boja if self._state == "error" else IVICA
        self._pill.oboji(povrsina, ivica, RING_WIDTH if self._busy else 1.0)

    def set_busy(self, busy: bool):
        """Zuta ivica kartice: snima, a nesto se paralelno obradjuje.

        Bez ovoga se tokom snimanja uopste ne vidi da prethodni segment jos
        putuje — tekst je zelen i dok se u pozadini nesto obradjuje.
        """
        if self._pill is None or busy == self._busy:
            return
        self._busy = busy
        self._osvezi()

    def hide(self):
        self.set_busy(False)
        if self._panel is not None and self._visible:
            self._panel.orderOut_(None)
        self._visible = False

    @property
    def visible(self) -> bool:
        return self._visible


# ---------------------------------------------------------------- prikaz uzivo

LIVE_MAX_WIDTH = 760.0
LIVE_MAX_HEIGHT = 260.0
LIVE_BOTTOM = 12.0        # dole, tik iznad Dock-a (1.101)
LIVE_CHARS = 400          # koliko poslednjih znakova stoji na ekranu
# Izgled po uzoru na Agent Desk (1.115): tamna kartica, squircle uglovi, tanka
# ivica. Zamenjuje crnu kutiju ostrih ivica iz 1.101. Sirina je ista, tekst levo.
TITL_FONT = 17.0
TITL_PAD_X = 20.0         # unutrasnji luft kartice levo i desno
TITL_PAD_Y = 16.0         # i gore i dole
TITL_RAZMAK = 5.0         # dodatni razmak izmedju redova (red oko 1,5 slova)
PLACEHOLDER = "Listening…"
KOPIRANO = "Copied"
# 1.104: okvir raste red po red do LIVE_REDOVA, posle toga se vide samo
# poslednji redovi (stari izlaze gore), bez velikog praznog pravougaonika.
LIVE_REDOVA = 5


def visina_za_redove(redova, visina_reda, razmak, pad) -> float:
    """Visina okvira sa tacno `redova` redova teksta i luftom gore i dole."""
    if redova <= 0:
        return 0.0
    return math.ceil(redova * visina_reda + (redova - 1) * razmak + 2 * pad)


class TitlView(AppKit.NSView):
    """Prelomljen tekst; povrsinu, ivicu i uglove crta sloj kartice ispod."""

    def initWithFrame_(self, frame):
        self = objc.super(TitlView, self).initWithFrame_(frame)
        if self is None:
            return None
        self.storage = AppKit.NSTextStorage.alloc().init()
        self.lm = AppKit.NSLayoutManager.alloc().init()
        self.container = AppKit.NSTextContainer.alloc().initWithContainerSize_(
            AppKit.NSMakeSize(frame.size.width - 2 * TITL_PAD_X, 1e5)
        )
        self.container.setLineFragmentPadding_(0)
        self.lm.addTextContainer_(self.container)
        self.storage.addLayoutManager_(self.lm)
        self.visina_reda = 0.0
        self.pomak = 0.0
        return self

    def isFlipped(self):
        return True

    @objc.python_method
    def postavi(self, text, boja, font, istaknuto=0, boja_istaknutog=None):
        stil = AppKit.NSMutableParagraphStyle.alloc().init()
        stil.setAlignment_(AppKit.NSTextAlignmentLeft)
        stil.setLineBreakMode_(AppKit.NSLineBreakByWordWrapping)
        stil.setLineSpacing_(TITL_RAZMAK)
        self.visina_reda = self.lm.defaultLineHeightForFont_(font)
        attrs = {
            AppKit.NSFontAttributeName: font,
            AppKit.NSForegroundColorAttributeName: boja,
            AppKit.NSParagraphStyleAttributeName: stil,
        }
        niz = AppKit.NSMutableAttributedString.alloc().initWithString_attributes_(text, attrs)
        if istaknuto:
            niz.addAttribute_value_range_(
                AppKit.NSForegroundColorAttributeName, boja_istaknutog,
                AppKit.NSMakeRange(0, istaknuto))
        self.storage.setAttributedString_(niz)
        self.setNeedsDisplay_(True)

    @objc.python_method
    def sirina_teksta(self, width):
        self.container.setContainerSize_(AppKit.NSMakeSize(width - 2 * TITL_PAD_X, 1e5))

    @objc.python_method
    def redovi(self):
        """Pravougaonik svakog reda (koriscen deo), odozgo nadole."""
        self.lm.ensureLayoutForTextContainer_(self.container)
        out = []
        i, n = 0, self.lm.numberOfGlyphs()
        while i < n:
            rect, opseg = self.lm.lineFragmentUsedRectForGlyphAtIndex_effectiveRange_(i, None)
            out.append((rect, opseg))
            i = opseg.location + opseg.length
        return out

    @objc.python_method
    def visina(self) -> float:
        redovi = self.redovi()
        if not redovi:
            return 0.0
        poslednji = redovi[-1][0]
        return math.ceil(poslednji.origin.y + self.visina_reda + 2 * TITL_PAD_Y)

    def drawRect_(self, dirty):
        redovi = self.redovi()
        if not redovi:
            return
        # Kad ima vise od LIVE_REDOVA, tekst ide nagore (`pomak`) i sece se
        # na unutrasnjem luftu, pa se vide samo poslednji redovi.
        b = self.bounds()
        AppKit.NSGraphicsContext.saveGraphicsState()
        AppKit.NSBezierPath.clipRect_(NSMakeRect(
            0, TITL_PAD_Y, b.size.width, max(0.0, b.size.height - 2 * TITL_PAD_Y)))
        self.lm.drawGlyphsForGlyphRange_atPoint_(
            AppKit.NSMakeRange(0, self.lm.numberOfGlyphs()),
            AppKit.NSMakePoint(TITL_PAD_X, TITL_PAD_Y - self.pomak),
        )
        AppKit.NSGraphicsContext.restoreGraphicsState()


class LivePanel:
    """Okvir sa prepisom koji se ispisuje DOK govoris, u tamnoj kutiji fiksne sirine.

    Postoji zato sto direktan upis u aktivno polje stize tek kad Gemini potvrdi
    celinu. Ovde se vidi i medjurezultat, koji se u polje namerno NE kuca:
    model sme da ga promeni, pa bi kasnija izmena obrisala rucnu ispravku.

    Izgled (od 1.115): tamna kartica kao u Agent Desku, fiksne sirine, dole,
    tekst levo. Kad prepis kasni, ivica je zuta i povrsina blago zuta; kad je
    veza pala, isto to u crvenom. Kad polje sigurno nije izabrano, zuti su samo
    ivica i oznaka („Listening…”, „Copied”). Tekst se pri tome ne pomera.

    Panel je `NonactivatingPanel`, propusta klik i nikad ne uzima fokus, jer
    tekst mora da ode u polje koje je bilo aktivno pre diktata.
    Svi metodi se zovu SAMO sa glavne niti.
    """

    def __init__(self, avoid_pill=False):
        self.avoid_pill = avoid_pill
        self._panel = None
        self._view = None
        self._delayed = False
        self._error = False
        self._bez_polja = False
        self._status = 0          # koliko znakova na pocetku je poruka stanja
        self._visible = False
        self._text = ""
        self._font = AppKit.NSFont.systemFontOfSize_weight_(
            TITL_FONT, AppKit.NSFontWeightRegular
        )

    @property
    def visible(self) -> bool:
        return self._visible

    def _build(self):
        if self._panel is not None:
            return
        style = (
            AppKit.NSWindowStyleMaskBorderless
            | AppKit.NSWindowStyleMaskNonactivatingPanel
        )
        panel = AppKit.NSPanel.alloc().initWithContentRect_styleMask_backing_defer_(
            NSMakeRect(0, 0, LIVE_MAX_WIDTH, 40),
            style,
            AppKit.NSBackingStoreBuffered,
            False,
        )
        panel.setLevel_(AppKit.NSScreenSaverWindowLevel)
        # Bez senke: ona je ispod donje ivice pravila siv pojas (1.102).
        panel.setOpaque_(False)
        panel.setBackgroundColor_(AppKit.NSColor.clearColor())
        panel.setHasShadow_(False)
        panel.setIgnoresMouseEvents_(True)
        panel.setReleasedWhenClosed_(False)
        panel.setHidesOnDeactivate_(False)
        panel.setBecomesKeyOnlyIfNeeded_(True)
        panel.setCollectionBehavior_(
            AppKit.NSWindowCollectionBehaviorCanJoinAllSpaces
            | AppKit.NSWindowCollectionBehaviorFullScreenAuxiliary
            | AppKit.NSWindowCollectionBehaviorStationary
            | AppKit.NSWindowCollectionBehaviorIgnoresCycle
        )
        view = TitlView.alloc().initWithFrame_(NSMakeRect(0, 0, LIVE_MAX_WIDTH, 40))
        kartica = _Kartica(NSMakeRect(0, 0, LIVE_MAX_WIDTH, 40))
        kartica.pogled.addSubview_(view)
        panel.setContentView_(kartica.pogled)
        self._kartica = kartica
        self._panel = panel
        self._view = view

    def set_delayed(self, delayed: bool):
        """Prepis kasni: ivica i povrsina kartice pozute, bez poruke."""
        self._stanje("_delayed", delayed)

    def set_error(self, error: bool):
        """Veza je pala za stalno: ista kartica u crvenom, uz poruku stanja."""
        self._stanje("_error", error)

    def set_bez_polja(self, bez_polja: bool):
        """Fokus sigurno nije u polju: zuta ivica i oznaka, povrsina ista."""
        self._stanje("_bez_polja", bez_polja)

    def _stanje(self, polje, novo):
        self._build()
        if bool(novo) == getattr(self, polje):
            return
        setattr(self, polje, bool(novo))
        if self._error:
            self._kartica.oboji(CRVENA_POVRSINA, CRVENO, 2.0)
        elif self._delayed:
            self._kartica.oboji(ZUTA_POVRSINA, ZUTO, 2.0)
        elif self._bez_polja:
            self._kartica.oboji(POVRSINA, ZUTO, 2.0)
        else:
            self._kartica.oboji(POVRSINA, IVICA, 1.0)
        self._crtaj()

    def _boja_teksta(self):
        if self._bez_polja and not self._error and self._text in ("", PLACEHOLDER, KOPIRANO):
            return _nscolor(ZUTO)
        return _nscolor(PRIGUSENO if self._text in ("", PLACEHOLDER) else TEKST)

    def _width(self) -> float:
        screen = AppKit.NSScreen.mainScreen()
        if screen is None:
            return LIVE_MAX_WIDTH
        return min(LIVE_MAX_WIDTH, max(320.0, screen.visibleFrame().size.width - 160))

    def _height(self, text, width) -> float:
        """Visina do LIVE_REDOVA redova; visak teksta ide nagore (`pomak`)."""
        self._view.sirina_teksta(width)
        self._view.postavi(
            text or " ", self._boja_teksta(), self._font, self._status,
            _nscolor(CRVEN_TEKST if self._error else PRIGUSENO))
        sadrzaj = self._view.visina()
        visina = min(LIVE_MAX_HEIGHT, sadrzaj, visina_za_redove(
            LIVE_REDOVA, self._view.visina_reda, TITL_RAZMAK, TITL_PAD_Y))
        self._view.pomak = max(0.0, sadrzaj - visina)
        return visina

    def _crtaj(self):
        if not self._text:
            return
        width = self._width()
        height = self._height(self._text, width)
        screen = AppKit.NSScreen.mainScreen()
        if screen is None:
            return
        v = screen.visibleFrame()
        # Kad je pilula sa vremenom takodje na dnu, okvir ide iznad nje.
        dno = LIVE_BOTTOM + (HEIGHT + 14 if self.avoid_pill else 0)
        x = v.origin.x + (v.size.width - width) / 2
        y = v.origin.y + dno
        self._panel.setFrame_display_(NSMakeRect(x, y, width, height), True)
        self._kartica.velicina(width, height)
        self._view.setFrame_(NSMakeRect(0, 0, width, height))
        self._view.setNeedsDisplay_(True)

    # ------------------------------------------------------------------

    def show(self, text="", status=""):
        self._build()
        self.set_text(text, status=status)
        self._panel.orderFrontRegardless()
        self._visible = True

    def set_text(self, text, status=""):
        self._build()
        # Samo rep: dug diktat bi inace prerastao ekran, a gleda se ionako
        # poslednja recenica.
        clean = " ".join((text or "").split())[-(180 if status else LIVE_CHARS):]
        prikaz = (status + "\n" + (clean or PLACEHOLDER)) if status else (clean or PLACEHOLDER)
        if prikaz == self._text:
            return
        self._text = prikaz
        self._status = len(status.encode("utf-16-le")) // 2      # NSRange broji UTF-16
        self._crtaj()

    def hide(self):
        if self._panel is not None and self._visible:
            self._panel.orderOut_(None)
        self._visible = False
        self._text = ""
        if self._view is not None:
            self.set_delayed(False)
            self.set_error(False)
            self.set_bez_polja(False)
