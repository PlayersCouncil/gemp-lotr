/**
 * Where the adventure path's cards go (the legacy AdvPathCardGroup.layoutCards): its sites one under the other at the
 * path's width, 5px apart or squeezed together so the last one ends at the bottom, and the cards attached to a site
 * upright behind it. Pure, in px from the path's corner; each place rounded down, as the legacy group's were
 * (layoutCardElem), after adding up in floating point as it did.
 */

/** Where one place on the path goes: its site's top, and its attached cards' top and left edges. */
export interface PathPlace {
  top: number;
  attachedTop: number;
  attachedLefts: readonly number[];
}

/**
 * `attached`: how many cards are attached to each place on the path, in its order (the open spot of a sandbox has
 * none). A site with attached cards takes a tenth of its height more room above it and below it; its attached cards
 * are as wide as it is high and as high as it is wide, their middle level with its own, one in the middle or several
 * spread from the path's left edge to its right.
 */
export function pathLayout(width: number, height: number, attached: readonly number[]): PathPlace[] {
  const count = attached.length;
  const siteHeight = Math.floor((width * 350) / 490);
  let total = 0;
  for (const cards of attached) {
    total += siteHeight;
    if (cards > 0) total += siteHeight * 0.2;
  }
  const gap = Math.min(5, (height - total) / (count - 1));
  // How far an attached card reaches out above and below its site, and how far it can be moved sideways
  const spare = width - siteHeight;
  let y = 0;
  return attached.map((cards) => {
    if (cards > 0) y += siteHeight * 0.1;
    const place: PathPlace = {
      top: Math.floor(y),
      attachedTop: Math.floor(y - spare / 2),
      attachedLefts: Array.from({ length: cards }, (_, i) =>
        Math.floor(cards === 1 ? spare / 2 : (i * spare) / (cards - 1)),
      ),
    };
    if (cards > 0) y += siteHeight * 0.1;
    y += siteHeight + gap;
    return place;
  });
}
