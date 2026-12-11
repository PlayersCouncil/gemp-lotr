import { pathLayout } from './adventure-path-layout';

// The expected places are the ones AdvPathCardGroup.layoutCards gives for the same box (its code run as it is)

describe('pathLayout', () => {
  it('stacks the sites 5px apart, or squeezed so the last ends at the bottom', () => {
    // 146px wide: sites 104px high
    expect(pathLayout(146, 600, [0, 0, 0]).map((place) => place.top)).toEqual([0, 109, 218]);
    // (533 - 6 * 104) / 5 = -18.2 apart
    expect(pathLayout(146, 533, [0, 0, 0, 0, 0, 0]).map((place) => place.top)).toEqual([0, 85, 171, 257, 343, 429]);
  });

  it('makes room around a site with attached cards and centres one behind it, as AdvPathCardGroup did', () => {
    // 146 wide, sites 104 high: a tenth more room above and below; the card 104 wide, reaching 21px above and below
    const [first, second, third] = pathLayout(146, 600, [0, 1, 0]);
    expect(first).toEqual({ top: 0, attachedTop: -21, attachedLefts: [] });
    // 104 + 5 + 10.4
    expect(second).toEqual({ top: 119, attachedTop: 98, attachedLefts: [21] });
    // 119.4 + 10.4 + 104 + 5
    expect(third?.top).toBe(238);
  });

  it('spreads several attached cards from the left edge to the right', () => {
    const [site] = pathLayout(146, 600, [3]);
    expect(site).toEqual({ top: 10, attachedTop: -11, attachedLefts: [0, 21, 42] });
  });

  it('squeezes the sites with the room around the attached ones counted, as the legacy group did', () => {
    // (400 - 4 * 104 - 2 * 20.8) / 3 = -19.2 apart (the numbers game.html's group gives)
    expect(pathLayout(146, 400, [1, 0, 1, 0]).map((place) => place.top)).toEqual([10, 105, 200, 296]);
  });
});
