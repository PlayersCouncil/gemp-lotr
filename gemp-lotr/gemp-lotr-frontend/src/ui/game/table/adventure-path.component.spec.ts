import { TestBed } from '@angular/core/testing';
import { readPuzzleSlots } from '../../../core/game/table-edit/puzzle-slots';
import { TableEdit } from '../../../core/game/table-edit/table-edit.service';
import { provideTestCardInteractions } from '../../../testing/card-interactions';
import { fakeTableEdit, PUZZLE_SLOTS } from '../../../testing/table-edit';
import { PuzzlePopups } from '../table-edit/puzzle-popups';
import { PathPopups } from '../table-edit/path-popups';
import { AdventurePathComponent } from './adventure-path.component';
import { GameCardViews } from '../../../core/game/table/game-card-views';

describe('AdventurePathComponent', () => {
  it('ends with the open spot for the next site while one can be laid, counted with the sites', () => {
    TestBed.configureTestingModule({ providers: [PathPopups, { provide: GameCardViews, useValue: {} }] });
    const fixture = TestBed.createComponent(AdventurePathComponent);
    fixture.componentRef.setInput('sites', []);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.style.getPropertyValue('--gd-path-count')).toBe('0');
    expect(host.querySelector('gd-site-spot')).toBeNull();
    fixture.componentRef.setInput('spot', 1);
    fixture.detectChanges();
    expect(host.style.getPropertyValue('--gd-path-count')).toBe('1');
    const spot = host.querySelector<HTMLElement>('gd-site-spot.gd-game-path__spot')!;
    expect(spot.style.getPropertyValue('--gd-path-index')).toBe('0');
    expect(spot.querySelector('button')?.dataset['site']).toBe('1');
  });

  it("draws a puzzle's slot for a site in place of the site of its number, where that site would go", () => {
    TestBed.configureTestingModule({
      providers: [
        ...provideTestCardInteractions(),
        PathPopups,
        PuzzlePopups,
        { provide: TableEdit, useValue: fakeTableEdit({ level: 'puzzle', tools: [] }) },
        { provide: GameCardViews, useValue: {} },
      ],
    });
    const fixture = TestBed.createComponent(AdventurePathComponent);
    const site = (index: number) => ({ card: { id: `s${index}`, index }, under: [], players: [] });
    fixture.componentRef.setInput('sites', [site(1), site(2)]);
    const [condition] = readPuzzleSlots(PUZZLE_SLOTS);
    const slotFor = (number: number) => ({ ...condition!, id: `site${number}`, zone: 'site', siteNumber: number });
    // (a slot for a site the path does not have is not drawn here)
    fixture.componentRef.setInput(
      'slots',
      [2, 1, 4].map((number) => ({ slot: slotFor(number), card: null })),
    );
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.style.getPropertyValue('--gd-path-count')).toBe('2');
    expect(host.querySelector(':scope > button.gd-card')).toBeNull();
    const slots = [...host.querySelectorAll<HTMLElement>('gd-puzzle-slot.gd-game-path__spot')];
    expect(slots.map((slot) => [slot.dataset['site'], slot.style.getPropertyValue('--gd-path-index')])).toEqual([
      ['1', '0'],
      ['2', '1'],
    ]);
    expect(slots[1]!.querySelector<HTMLElement>('.gd-puzzle-slot')?.dataset).toMatchObject({
      slot: 'site2',
      shape: 'site',
    });
  });
});
