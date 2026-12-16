import { TestBed } from '@angular/core/testing';
import { FilledSlot } from '../../../core/game/table-edit/puzzle-backend';
import { readPuzzleSlots } from '../../../core/game/table-edit/puzzle-slots';
import { TableEdit } from '../../../core/game/table-edit/table-edit.service';
import { provideTestCardInteractions } from '../../../testing/card-interactions';
import { fakeTableEdit } from '../../../testing/table-edit';
import { PuzzlePopups } from './puzzle-popups';
import { PuzzleStripComponent, STRIP_GAP, stripFit } from './puzzle-strip.component';

describe('PuzzleStripComponent', () => {
  const slots = readPuzzleSlots([
    { id: 'tale1', label: 'a tale', zone: 'deck', position: 3 },
    { id: 'tale2', label: 'a tale', zone: 'deck', position: 4 },
    { id: 'theirs', label: 'a minion', zone: 'hand', seat: 'opponent' },
  ]);

  function render(filled: FilledSlot[]) {
    TestBed.configureTestingModule({
      providers: [
        ...provideTestCardInteractions(),
        PuzzlePopups,
        { provide: TableEdit, useValue: fakeTableEdit({ level: 'puzzle', tools: [] }) },
      ],
    });
    const fixture = TestBed.createComponent(PuzzleStripComponent);
    fixture.componentRef.setInput('slots', filled);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('is headed "Deck Cards" for places in a draw deck, each slot saying where its card goes', () => {
    const el = render(slots.slice(0, 2).map((slot) => ({ slot, card: null })));
    const section = el.querySelector<HTMLElement>('section.gd-puzzle-strip')!;
    const heading = section.querySelector<HTMLElement>('.gd-puzzle-strip__heading')!;
    expect([heading.textContent, heading.title]).toEqual(['Deck Cards', 'Deck Cards']);
    expect(section.getAttribute('aria-labelledby')).toBe(heading.id);
    const shown = [...section.querySelectorAll<HTMLElement>('.gd-puzzle-strip__slots .gd-puzzle-slot')];
    expect(
      shown.map((slot) => [slot.dataset['slot'], slot.querySelector('.gd-puzzle-slot__place')?.textContent]),
    ).toEqual([
      ['tale1', 'Deck, 3rd'],
      ['tale2', 'Deck, 4th'],
    ]);
  });

  it('is headed "Additional Cards" when any slot in it is not in a draw deck', () => {
    const el = render(slots.map((slot) => ({ slot, card: null })));
    expect(el.querySelector('.gd-puzzle-strip__heading')?.textContent).toBe('Additional Cards');
    expect(el.querySelectorAll('gd-puzzle-slot')).toHaveLength(3);
  });

  it('keeps room in its row for a card per slot, half of one more, and the spaces between and beside them', () => {
    const fit = stripFit(4);
    expect(fit.horizontal).toBe(false);
    // (4 slots, half a card, 5 spaces of STRIP_GAP, a twentieth to spare)
    expect(fit.span).toBeCloseTo(4 + 0.5 + 5 * STRIP_GAP + 0.05, 10);
  });
});
