import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoImageCardComponent } from './no-image-card.component';

describe('NoImageCardComponent', () => {
  function render(blueprintId: string, name: string | null): ComponentFixture<NoImageCardComponent> {
    const fixture = TestBed.createComponent(NoImageCardComponent);
    fixture.componentRef.setInput('blueprintId', blueprintId);
    fixture.componentRef.setInput('name', name);
    fixture.detectChanges();
    return fixture;
  }
  const texts = (fixture: ComponentFixture<NoImageCardComponent>) =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('.gd-no-image-card__face > span')).map(
      (span) => [span.className, span.textContent],
    );

  it('says there is no image, with the card’s name and blueprint ID as text (DOM contract)', () => {
    expect(texts(render('1_12', 'Gimli, Dwarf of Erebor'))).toEqual([
      ['gd-no-image-card__label', 'No image'],
      ['gd-no-image-card__name', 'Gimli, Dwarf of Erebor'],
      ['gd-no-image-card__id', '1_12'],
    ]);
  });

  it('shows only the blueprint ID of a card whose name is not known', () => {
    expect(texts(render('19_999', null))).toEqual([
      ['gd-no-image-card__label', 'No image'],
      ['gd-no-image-card__id', '19_999'],
    ]);
  });
});
