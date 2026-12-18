import { TestBed } from '@angular/core/testing';
import { provideTestCardInteractions } from '../../../testing/card-interactions';
import { ChooserCard, ChooserCardsComponent } from './chooser-cards.component';

describe('ChooserCardsComponent', () => {
  function render(recent: ChooserCard[], inGame: ChooserCard[], disabled = false) {
    TestBed.configureTestingModule({ providers: [...provideTestCardInteractions()] });
    const fixture = TestBed.createComponent(ChooserCardsComponent);
    fixture.componentRef.setInput('recent', recent);
    fixture.componentRef.setInput('inGame', inGame);
    fixture.componentRef.setInput('disabled', disabled);
    const chosen: ChooserCard[] = [];
    fixture.componentInstance.chosen.subscribe((card) => chosen.push(card));
    fixture.detectChanges();
    return { el: fixture.nativeElement as HTMLElement, chosen };
  }

  const many = Array.from({ length: 30 }, (_, i) => ({ blueprintId: `1_${i + 1}`, name: `Card ${i + 1}` }));

  it('lists Recent and In this scenario, each headed, as a list of its own; a card pressed is chosen', () => {
    const { el, chosen } = render([{ blueprintId: '1_2', name: 'Gandalf' }], many);
    expect(el.classList.contains('gd-edit-chooser__list')).toBe(true);
    const rows = [...el.children].map((row) => row.getAttribute('data-section') ?? row.getAttribute('data-chooser'));
    expect(rows.slice(0, 3)).toEqual(['recent', 'recent', 'scenario']);
    expect(rows).toHaveLength(1 + 1 + 1 + 30);
    expect(el.querySelectorAll('button[role="menuitem"][data-chooser="scenario"]')).toHaveLength(30);
    el.querySelector<HTMLButtonElement>('[data-blueprint="1_7"]')!.click();
    expect(chosen).toEqual([{ blueprintId: '1_7', name: 'Card 7' }]);
  });

  it('is no list while it has no card, and its cards are off while the table is busy', () => {
    expect(render([], []).el.classList.contains('gd-edit-chooser__list')).toBe(false);
    TestBed.resetTestingModule();
    const { el } = render([], many.slice(0, 2), true);
    expect([...el.querySelectorAll('button')].every((button) => button.disabled)).toBe(true);
  });
});
