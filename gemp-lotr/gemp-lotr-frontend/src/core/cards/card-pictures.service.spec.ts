import { TestBed } from '@angular/core/testing';
import { CardPictures } from './card-pictures.service';

describe('CardPictures', () => {
  it('counts a card with no picture, and one whose picture failed, as missing', () => {
    const pictures = TestBed.inject(CardPictures);
    expect(pictures.missing('')).toBe(true);
    expect(pictures.missing(null)).toBe(true);
    expect(pictures.missing('a.jpg')).toBe(false);
    pictures.fail('a.jpg');
    pictures.fail('a.jpg');
    pictures.fail('');
    expect(pictures.missing('a.jpg')).toBe(true);
    expect(pictures.missing('b.jpg')).toBe(false);
  });
});
