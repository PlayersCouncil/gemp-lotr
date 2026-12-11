import { TestBed } from '@angular/core/testing';
import { CardInfoService } from '../../../core/cards/card-info.service';
import { CardView } from '../../../core/cards/card-view';
import { foilOverlayImage } from '../../../core/cards/foil-presentation';
import { THEME_BEHAVIOUR, ThemeService } from '../../../core/platform/theme.service';
import { provideTestCardInteractions } from '../../../testing/card-interactions';
import { CardInfoComponent, ZOOM_COOKIE } from './card-info.component';
import { TEST_WIKI, testPicture } from '../../../testing/card-images';

const CARD: CardView = {
  blueprintId: '1_2',
  zone: 'COLLECTION',
  ref: null,
  role: 'card',
  imageUrl: '',
  horizontal: false,
  errata: false,
  foilImage: null,
  border: true,
  count: null,
  overlayImage: null,
};
const META_SITE_MODIFIER: CardView = { ...CARD, blueprintId: '90_1' };

describe('CardInfoComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: provideTestCardInteractions() }));

  let info: CardInfoService;
  let cookies: string[];
  let spies: { mockRestore(): void }[];

  beforeEach(() => {
    cookies = [];
    spies = [
      vi.spyOn(document, 'cookie', 'get').mockReturnValue(`${ZOOM_COOKIE}=0.7`),
      vi.spyOn(document, 'cookie', 'set').mockImplementation((cookie: string) => void cookies.push(cookie)),
    ];
    info = TestBed.inject(CardInfoService);
  });

  afterEach(() => spies.forEach((spy) => spy.mockRestore()));

  async function render() {
    const fixture = TestBed.createComponent(CardInfoComponent);
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const dialog = el.querySelector<HTMLDialogElement>('dialog.gd-card-info')!;
    const click = async (selector: string) => {
      (el.querySelector(selector) as HTMLElement).dispatchEvent(new MouseEvent('click', { bubbles: true }));
      await fixture.whenStable();
    };
    return { fixture, el, dialog, click };
  }

  it('is a closed native dialog until a card is shown', async () => {
    const { fixture, dialog } = await render();
    expect(dialog.open).toBe(false);
    expect(dialog.children.length).toBe(0);
    info.show(CARD);
    await fixture.whenStable();
    expect(dialog.open).toBe(true);
    info.close();
    await fixture.whenStable();
    expect(dialog.open).toBe(false);
  });

  it('shows the card, its wiki link and the size slider (DOM contract)', async () => {
    const { fixture, dialog } = await render();
    info.show(CARD);
    await fixture.whenStable();
    expect(dialog.querySelector('.gd-card-info__header .gd-card-info__title')!.textContent).toBe('Card Information');
    expect(dialog.querySelector('button.gd-card-info__close')!.getAttribute('aria-label')).toBe('Close');
    const zoom = dialog.querySelector<HTMLInputElement>('input[type="range"].gd-card-info__zoom')!;
    expect([zoom.min, zoom.max, zoom.step, zoom.value]).toEqual(['0.4', '1', '0.1', '0.7']);
    expect(dialog.style.getPropertyValue('--gd-card-info-zoom')).toBe('0.7');
    // showModal focuses it, as the legacy dialog focused the slider's handle
    expect(zoom.hasAttribute('autofocus')).toBe(true);
    const card = dialog.querySelector<HTMLElement>('.gd-card-info__card')!;
    expect(card.dataset['orientation']).toBe('vertical');
    expect(card.hasAttribute('data-flippable')).toBe(true);
    expect(card.querySelector<HTMLImageElement>('img.gd-card-info__image')!.src).toBe(
      testPicture('EN/01/LOTR-EN01S002.0_card.jpg'),
    );
    expect(dialog.querySelector<HTMLAnchorElement>('a.gd-card-info__wiki')!.href).toBe(
      `${TEST_WIKI}The_One_Ring,_The_Ruling_Ring_(1C2)`,
    );
  });

  it('is headed by the title the page gives the card, and shows the picture the page gave it', async () => {
    const { fixture, dialog } = await render();
    info.show({ ...CARD, imageUrl: testPicture('EN/V3/LOTR-ENV3S019.0_card.jpg') }, 'Gandalf (original)');
    await fixture.whenStable();
    expect(dialog.querySelector('.gd-card-info__title')!.textContent).toBe('Gandalf (original)');
    expect(dialog.querySelector<HTMLImageElement>('img.gd-card-info__image')!.src).toBe(
      testPicture('EN/V3/LOTR-ENV3S019.0_card.jpg'),
    );
    // another card without a title: the default again
    info.show(CARD);
    await fixture.whenStable();
    expect(dialog.querySelector('.gd-card-info__title')!.textContent).toBe('Card Information');
    info.show(CARD, 'A');
    info.close();
    expect(info.title()).toBeNull();
  });

  it('flips the card when it is clicked, and starts a new card face up', async () => {
    const { fixture, dialog, click } = await render();
    info.show(CARD);
    await fixture.whenStable();
    await click('.gd-card-info__flip');
    const card = dialog.querySelector<HTMLElement>('.gd-card-info__card')!;
    expect(card.dataset['flipped']).toBe('back');
    expect(card.querySelector('img')!.src).toBe(testPicture('EN/00/LOTR-EN00S000.0_card.jpg'));
    expect(info.isOpen()).toBe(true);
    info.show({ ...CARD, blueprintId: '1_3' });
    await fixture.whenStable();
    expect(dialog.querySelector('.gd-card-info__card')!.hasAttribute('data-flipped')).toBe(false);
  });

  it("draws a foil card's layer as the small card draws it, by the foil setting: animated, static or none", async () => {
    const { fixture, dialog } = await render();
    const shown: (string | null)[] = [];
    for (const presentation of ['animated', 'static', 'none'] as const) {
      info.show({ ...CARD, blueprintId: `1_${shown.length + 1}*`, foilImage: foilOverlayImage(presentation) });
      await fixture.whenStable();
      const card = dialog.querySelector<HTMLElement>('.gd-card-info__card')!;
      shown.push(card.querySelector('img.gd-card-info__foil')?.getAttribute('src') ?? null);
      expect(card.hasAttribute('data-foil')).toBe(presentation !== 'none');
    }
    expect(shown).toEqual([foilOverlayImage('animated'), foilOverlayImage('static'), null]);
    expect(shown[0]).toContain('foil.gif');
  });

  it("opens a card drawn face down (a game's hindered card) on its front, and flips it to its back", async () => {
    const { fixture, dialog, click } = await render();
    const back = testPicture('EN/00/LOTR-EN00S000.0_card.jpg');
    info.show({ ...CARD, blueprintId: '1_7', imageUrl: back, faceDown: true });
    await fixture.whenStable();
    const card = dialog.querySelector<HTMLElement>('.gd-card-info__card')!;
    expect(card.querySelector('img')!.src).toBe(testPicture('EN/01/LOTR-EN01S007.0_card.jpg'));
    await click('.gd-card-info__flip');
    expect(card.dataset['flipped']).toBe('back');
    expect(card.querySelector('img')!.src).toBe(back);
  });

  it("closes on a click anywhere else, but not on the link or the slider, nor a meta-site modifier's card", async () => {
    const { fixture, click } = await render();
    info.show(META_SITE_MODIFIER);
    await fixture.whenStable();
    await click('.gd-card-info__zoom');
    expect(info.isOpen()).toBe(true);
    await click('.gd-card-info__card');
    expect(info.isOpen()).toBe(false);
    info.show(CARD);
    await fixture.whenStable();
    await click('dialog');
    expect(info.isOpen()).toBe(false);
  });

  it('does not flip a card drawn as a meta-site modifier from outside sets 90-94 (one the game names)', async () => {
    const { fixture, dialog, click } = await render();
    info.show({
      ...CARD,
      blueprintId: '1_7',
      imageUrl: testPicture('visual.jpg'),
      overlayImage: testPicture('mod.jpg'),
    });
    await fixture.whenStable();
    expect(dialog.querySelector('.gd-card-info__card')!.hasAttribute('data-flippable')).toBe(false);
    await click('.gd-card-info__flip');
    expect(info.isOpen()).toBe(false);
  });

  it('closes on a click on the frame around the picture, which does not flip the card', async () => {
    const { fixture, click } = await render();
    info.show(CARD);
    await fixture.whenStable();
    await click('.gd-card-info__image');
    expect(info.isOpen()).toBe(false);
  });

  describe('a press outside the dialog', () => {
    async function renderWithCard() {
      const rendered = await render();
      const card = document.createElement('button');
      card.className = 'gd-card';
      const activated = vi.fn();
      card.addEventListener('click', activated);
      card.addEventListener('contextmenu', activated);
      document.body.appendChild(card);
      info.show(CARD);
      await rendered.fixture.whenStable();
      return { ...rendered, card, activated };
    }

    afterEach(() => document.querySelectorAll('button.gd-card').forEach((card) => card.remove()));

    it('on a card closes it and leaves the card alone', async () => {
      const { card, activated } = await renderWithCard();
      card.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(info.isOpen()).toBe(false);
      expect(activated).not.toHaveBeenCalled();
    });

    it('with the right button closes it, without the browser menu', async () => {
      const { card, activated } = await renderWithCard();
      const press = new MouseEvent('contextmenu', { bubbles: true, cancelable: true });
      card.dispatchEvent(press);
      expect(info.isOpen()).toBe(false);
      expect(press.defaultPrevented).toBe(true);
      expect(activated).not.toHaveBeenCalled();
    });

    it('on another control closes it and lets the control work', async () => {
      await renderWithCard();
      const control = document.createElement('button');
      const used = vi.fn();
      control.addEventListener('click', used);
      document.body.appendChild(control);
      control.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      control.remove();
      expect(info.isOpen()).toBe(false);
      expect(used).toHaveBeenCalledOnce();
    });

    it('keeps it open for the click ending a drag up, but not for the next press', async () => {
      const { card, fixture } = await renderWithCard();
      info.showDragged(CARD);
      await fixture.whenStable();
      card.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(info.isOpen()).toBe(true);
      card.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      card.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
      card.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(info.isOpen()).toBe(false);
    });

    it('keeps it open after a long press, for the context menu and the click that end it, also on the dialog', async () => {
      const { fixture } = await renderWithCard();
      info.showDragged(CARD);
      await fixture.whenStable();
      const dialog = document.querySelector<HTMLElement>('dialog.gd-card-info')!;
      // A touch screen sends its mouse events once the finger is lifted: the dialog may now be under it
      const menu = new MouseEvent('contextmenu', { bubbles: true, cancelable: true });
      dialog.dispatchEvent(menu);
      expect(menu.defaultPrevented).toBe(true);
      dialog.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
      dialog.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }));
      expect(info.isOpen()).toBe(true);
      // The next tap on it closes it, as before
      dialog.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      dialog.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }));
      expect(info.isOpen()).toBe(false);
    });

    it('does nothing when it is closed', async () => {
      const { card, activated, fixture } = await renderWithCard();
      info.close();
      await fixture.whenStable();
      const press = new MouseEvent('contextmenu', { bubbles: true, cancelable: true });
      card.dispatchEvent(press);
      expect(press.defaultPrevented).toBe(false);
      expect(activated).toHaveBeenCalledOnce();
    });
  });

  describe('how it opens', () => {
    let show: ReturnType<typeof vi.fn>;
    let showModal: ReturnType<typeof vi.fn>;
    let spy: { mockRestore(): void };
    const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;

    beforeEach(() => {
      show = vi.fn(function (this: HTMLDialogElement) {
        this.setAttribute('open', '');
      });
      showModal = vi.fn(function (this: HTMLDialogElement) {
        this.setAttribute('open', '');
      });
      proto['show'] = show;
      proto['showModal'] = showModal;
    });

    afterEach(() => {
      delete proto['show'];
      delete proto['showModal'];
      spy.mockRestore();
    });

    async function open(modalElsewhere: boolean, plain = false) {
      const real = document.querySelector.bind(document);
      spy = vi
        .spyOn(document, 'querySelector')
        .mockImplementation((selector: string) =>
          selector === 'dialog:modal' ? (modalElsewhere ? document.createElement('dialog') : null) : real(selector),
        );
      const { fixture } = await render();
      fixture.componentRef.setInput('plain', plain);
      info.show(CARD);
      await fixture.whenStable();
    }

    it('is not modal in the classic theme', async () => {
      vi.spyOn(TestBed.inject(ThemeService), 'behaviour').mockReturnValue(THEME_BEHAVIOUR.classic);
      await open(false);
      expect(show).toHaveBeenCalledOnce();
      expect(showModal).not.toHaveBeenCalled();
    });

    it('is modal over another modal dialog, which would otherwise cover it', async () => {
      await open(true);
      expect(showModal).toHaveBeenCalledOnce();
    });

    it('is modal in a theme that wants that', async () => {
      vi.spyOn(TestBed.inject(ThemeService), 'behaviour').mockReturnValue({
        cardInfoModal: true,
        dialogsReturnFocus: true,
        guardSecondTap: true,
        tapMenuInCorner: false,
      });
      await open(false);
      expect(showModal).toHaveBeenCalledOnce();
    });

    it('is not modal where the page says so (something points at it), though the theme would want it', async () => {
      vi.spyOn(TestBed.inject(ThemeService), 'behaviour').mockReturnValue({
        cardInfoModal: true,
        dialogsReturnFocus: true,
        guardSecondTap: true,
        tapMenuInCorner: false,
      });
      await open(false, true);
      expect(show).toHaveBeenCalledOnce();
      expect(showModal).not.toHaveBeenCalled();
    });

    it("is modal over another modal dialog where the page says it needn't be", async () => {
      await open(true, true);
      expect(showModal).toHaveBeenCalledOnce();
    });
  });

  it('closes with Escape pressed inside it', async () => {
    const { fixture, dialog } = await render();
    info.show(CARD);
    await fixture.whenStable();
    dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(info.isOpen()).toBe(false);
  });

  it('closes with the close button and with Escape (the dialog closing)', async () => {
    const { fixture, dialog, click } = await render();
    info.show(CARD);
    await fixture.whenStable();
    await click('.gd-card-info__close');
    expect(info.isOpen()).toBe(false);
    info.show(CARD);
    await fixture.whenStable();
    dialog.dispatchEvent(new Event('close'));
    expect(info.isOpen()).toBe(false);
  });

  it('keeps a card shown again before the close event of its own closing came (a browser sends it later)', async () => {
    const { fixture, dialog } = await render();
    // As a browser: close() closes at once, and the close event comes later
    dialog.close = () => dialog.removeAttribute('open');
    info.show(CARD);
    await fixture.whenStable();
    info.close();
    await fixture.whenStable();
    info.show(CARD);
    dialog.dispatchEvent(new Event('close'));
    await fixture.whenStable();
    expect(info.isOpen()).toBe(true);
    expect(dialog.open).toBe(true);
  });

  it('remembers the size, and a click ending a slide does not close it', async () => {
    const { fixture, dialog, click } = await render();
    info.show(CARD);
    await fixture.whenStable();
    const zoom = dialog.querySelector<HTMLInputElement>('.gd-card-info__zoom')!;
    zoom.dispatchEvent(new Event('pointerdown'));
    zoom.value = '0.9';
    zoom.dispatchEvent(new Event('input'));
    zoom.dispatchEvent(new Event('pointerup'));
    // The release ended outside the slider: the click lands on the dialog
    await click('dialog');
    expect(info.isOpen()).toBe(true);
    expect(cookies[0]).toMatch(new RegExp(`^${ZOOM_COOKIE}=0\\.9; expires=.*; path=/gemp-lotr; SameSite=Lax$`));
    expect(dialog.style.getPropertyValue('--gd-card-info-zoom')).toBe('0.9');
    // The slide ends a moment later
    await new Promise((resolve) => setTimeout(resolve, 5));
    await click('dialog');
    expect(info.isOpen()).toBe(false);
  });

  it('keeps the size a press gave it, until the pointer moves (Firefox reads it again where the moved slider is)', async () => {
    const { fixture, dialog } = await render();
    info.show(CARD);
    await fixture.whenStable();
    const zoom = dialog.querySelector<HTMLInputElement>('.gd-card-info__zoom')!;
    const pointer = (type: string, x: number) => {
      const event = new MouseEvent(type, { clientX: x, bubbles: true });
      zoom.dispatchEvent(event);
    };
    const input = (value: string) => {
      zoom.value = value;
      zoom.dispatchEvent(new Event('input'));
    };
    pointer('pointerdown', 800);
    input('0.9');
    pointer('pointerup', 800);
    input('0.8');
    await fixture.whenStable();
    expect(dialog.style.getPropertyValue('--gd-card-info-zoom')).toBe('0.9');
    expect(zoom.value).toBe('0.9');
    // Once the press is over, or the pointer moved, the slider follows again
    await new Promise((resolve) => setTimeout(resolve, 5));
    pointer('pointerdown', 800);
    input('0.6');
    pointer('pointermove', 700);
    input('0.5');
    await fixture.whenStable();
    expect(dialog.style.getPropertyValue('--gd-card-info-zoom')).toBe('0.5');
  });
});
