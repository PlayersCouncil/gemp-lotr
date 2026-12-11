import { TestBed } from '@angular/core/testing';
import { FoilSetting } from './foil-setting';

describe('FoilSetting', () => {
  afterEach(() => {
    for (const path of ['/', '/gemp-lotr']) document.cookie = `foilPresentation=; path=${path}; max-age=0`;
  });

  it('reads the cookie as the page opens: static unless set, the true/false of before 2025 read', () => {
    for (const [saved, image] of [
      [null, '/gemp-lotr/images/holo.jpg'],
      ['animated', '/gemp-lotr/images/foil.gif'],
      ['none', null],
      ['true', '/gemp-lotr/images/foil.gif'],
      ['false', '/gemp-lotr/images/holo.jpg'],
    ] as const) {
      const cookie = vi.spyOn(document, 'cookie', 'get').mockReturnValue(saved ? `foilPresentation=${saved}` : '');
      TestBed.resetTestingModule();
      expect(TestBed.inject(FoilSetting).overlayImage()).toBe(image);
      cookie.mockRestore();
    }
  });

  it('a change applies at once and is written to the cookie', () => {
    const setting = TestBed.inject(FoilSetting);
    setting.set('none');
    expect(setting.presentation()).toBe('none');
    expect(setting.overlayImage()).toBeNull();
    setting.set('animated');
    expect(setting.overlayImage()).toBe('/gemp-lotr/images/foil.gif');
    const written = vi.spyOn(document, 'cookie', 'set');
    setting.set('static');
    expect(written.mock.calls.at(-1)?.[0]).toMatch(/^foilPresentation=static; .*path=\/gemp-lotr;/);
    written.mockRestore();
  });
});
