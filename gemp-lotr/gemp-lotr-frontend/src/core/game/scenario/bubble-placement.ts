/**
 * Where a scenario's message bubble goes on the screen, and how it is joined to what it is about. Pure geometry: the
 * view measures the things (the bubble, what it points at, what it must not cover, the cards about) and draws the
 * result.
 */
import { MessageSide } from './scenario-events';

export interface Rect {
  left: number;
  top: number;
  width: number;
  height: number;
}

/** The distance a bubble keeps from what it points at when nobody says: hundredths of the window's shorter side. */
export const STOCK_GAP = '1.8';
/** The bubble stays this far inside the edges of the view (px). */
const MARGIN = 8;
/** A bubble slid along a side still overlaps the thing's end by this much, for the pointer to point from (px). */
const LAP = 30;
/** The arrow keeps this far from the bubble's corners, and is this long (px). */
const ARROW_INSET = 14;

export function overlap(a: Rect, b: Rect): number {
  const x = Math.min(a.left + a.width, b.left + b.width) - Math.max(a.left, b.left);
  const y = Math.min(a.top + a.height, b.top + b.height) - Math.max(a.top, b.top);
  return x > 0 && y > 0 ? x * y : 0;
}

/** The rectangle around several; of one, that one itself; of none, null. */
export function around(rects: readonly Rect[]): Rect | null {
  const [first] = rects;
  if (!first) return null;
  if (rects.length === 1) return first;
  const left = Math.min(...rects.map((rect) => rect.left));
  const top = Math.min(...rects.map((rect) => rect.top));
  const right = Math.max(...rects.map((rect) => rect.left + rect.width));
  const bottom = Math.max(...rects.map((rect) => rect.top + rect.height));
  return { left, top, width: right - left, height: bottom - top };
}

/**
 * A gap as written, in pixels: a plain number is hundredths of the view's shorter side, which keeps its proportion
 * to the cards whatever the screen; "20px" is pixels. The first of `written` that says anything counts (the
 * message's, then the scenario's), else the stock distance.
 */
export function gapPixels(written: readonly (string | null)[], viewWidth: number, viewHeight: number): number {
  const said = written.find((gap) => gap !== null && gap !== '' && !Number.isNaN(Number.parseFloat(gap))) ?? STOCK_GAP;
  const amount = Number.parseFloat(said);
  return said.toLowerCase().includes('px') ? amount : (amount * Math.min(viewWidth, viewHeight)) / 100;
}

export type PlacedSide = 'above' | 'below' | 'left' | 'right' | 'none';

export interface Placement {
  left: number;
  top: number;
  /** The side of what it points at that the bubble is on; `none` when it points at nothing. */
  side: PlacedSide;
}

export interface PlacementInput {
  /** The bubble's size. */
  width: number;
  height: number;
  viewWidth: number;
  viewHeight: number;
  /** What the bubble points at (each on the screen); none: it goes near the middle. */
  anchors: readonly Rect[];
  gap: number;
  /** The side the message names, or auto. */
  side: MessageSide;
  /** What the bubble must not cover (what it points at, what is outlined or to be clicked, the answering buttons). */
  keepClear: readonly Rect[];
  /** Cards it would be a pity to cover, though not a mistake. */
  cards: readonly Rect[];
}

function price(spot: Rect, keepClear: readonly Rect[], cards: readonly Rect[]): number {
  let cost = 0;
  for (const rect of keepClear) cost += overlap(spot, rect) / 50;
  for (const rect of cards) cost += overlap(spot, rect) / 400;
  return cost;
}

/** Where the bubble goes. */
export function placeBubble(input: PlacementInput): Placement {
  const { width, height, viewWidth, viewHeight, gap, keepClear, cards } = input;
  const anchor = around(input.anchors);

  if (!anchor) {
    // About nothing in particular: as near the middle of the screen as leaves clear what must be
    const wantLeft = (viewWidth - width) / 2;
    const wantTop = Math.max(MARGIN, viewHeight * 0.38 - height / 2);
    const STEPS = 6;
    let free: (Placement & { cost: number }) | null = null;
    for (let column = 0; column <= STEPS; column++) {
      for (let row = 0; row <= STEPS; row++) {
        const left = MARGIN + ((viewWidth - width - MARGIN * 2) * column) / STEPS;
        const top = MARGIN + ((viewHeight - height - MARGIN * 2) * row) / STEPS;
        const cost =
          (Math.abs(left - wantLeft) + Math.abs(top - wantTop)) / 20 +
          price({ left, top, width, height }, keepClear, cards);
        if (free === null || cost < free.cost) free = { side: 'none', left, top, cost };
      }
    }
    // Where it would go by itself, if that is as good as anywhere
    const middle = price({ left: wantLeft, top: wantTop, width, height }, keepClear, cards);
    return free === null || middle <= free.cost
      ? { side: 'none', left: wantLeft, top: wantTop }
      : { side: free.side, left: free.left, top: free.top };
  }

  // A side the scenario names is the side it goes on, level with the middle of the thing, whatever cards that covers:
  // the author has seen what it covers. Only what it must not cover still slides it along that side. Left to itself
  // it goes on whichever side costs least, and, where they cost much the same, above first: a bubble over what it
  // points at reads before the thing, and keeps clear of the hand along the bottom.
  const named = input.side !== 'auto';
  const order: readonly Exclude<PlacedSide, 'none'>[] =
    input.side !== 'auto' ? [input.side] : ['above', 'right', 'left', 'below'];
  // Beside all of what it points at taken together; or, pointing at several things, beside any one of them
  const beside = input.anchors.length > 1 ? [anchor, ...input.anchors] : [anchor];
  let best: (Placement & { cost: number }) | null = null;
  beside.forEach((box, which) => {
    const centreX = box.left + box.width / 2;
    const centreY = box.top + box.height / 2;
    const right = box.left + box.width;
    const bottom = box.top + box.height;
    // On each side in turn: level with its middle if there is room, otherwise slid along towards one end or the
    // other, as far as still leaves the pointer something to point from
    const slideDown = [centreY - height / 2, box.top, bottom - height, bottom - LAP, box.top + LAP - height];
    const slideAcross = [centreX - width / 2, box.left, right - width, right - LAP, box.left + LAP - width];
    order.forEach((side, turn) => {
      for (let slide = 0; slide < 5; slide++) {
        const down = slideDown[slide] ?? 0;
        const across = slideAcross[slide] ?? 0;
        const candidate =
          side === 'right'
            ? { left: right + gap, top: down }
            : side === 'left'
              ? { left: box.left - gap - width, top: down }
              : side === 'below'
                ? { left: across, top: bottom + gap }
                : { left: across, top: box.top - gap - height };
        const left = Math.max(MARGIN, Math.min(candidate.left, viewWidth - width - MARGIN));
        const top = Math.max(MARGIN, Math.min(candidate.top, viewHeight - height - MARGIN));
        // How far it had to be pushed back onto the screen, and how much it covers of what it must not; earlier
        // sides win ties, and a little more, so the bubble doesn't hop about; level with the middle beats slid
        // along; and beside the lot beats beside one of them
        const cost =
          Math.abs(left - candidate.left) +
          Math.abs(top - candidate.top) +
          price({ left, top, width, height }, keepClear, named ? [] : cards) +
          turn * 4 +
          (slide === 0 ? 0 : 3 + slide) +
          (which === 0 ? 0 : 2);
        if (best === null || cost < best.cost) best = { side, left, top, cost };
      }
    });
  });
  const placed = best as (Placement & { cost: number }) | null;
  return placed
    ? { side: placed.side, left: placed.left, top: placed.top }
    : { side: 'none', left: MARGIN, top: MARGIN };
}

/** How the bubble is joined to what it is about. */
export type Pointer =
  /** Nothing to join (it points at nothing, or lies on what it is about). */
  | { kind: 'none' }
  /** A small arrow on the bubble's edge: which edge, and how far along it (px from the bubble's left or top). */
  | { kind: 'arrow'; edge: 'left' | 'right' | 'top' | 'bottom'; along: number }
  /** A thin line to each thing, from the bubble's edge to the thing's. */
  | { kind: 'lines'; lines: readonly { x1: number; y1: number; x2: number; y2: number }[] };

/** Where the line from the middle of one rectangle to the middle of another leaves the first. */
export function edgePoint(rect: Rect, towards: Rect): { x: number; y: number } {
  const cx = rect.left + rect.width / 2;
  const cy = rect.top + rect.height / 2;
  const dx = towards.left + towards.width / 2 - cx;
  const dy = towards.top + towards.height / 2 - cy;
  if (dx === 0 && dy === 0) return { x: cx, y: cy };
  const scale = Math.min(
    dx === 0 ? Infinity : rect.width / 2 / Math.abs(dx),
    dy === 0 ? Infinity : rect.height / 2 / Math.abs(dy),
  );
  return { x: cx + dx * scale, y: cy + dy * scale };
}

/**
 * Joins the bubble to what it is about. Sitting right beside the one thing, a small arrow on the bubble's edge does
 * that. Anywhere else (moved by hand, set further off, beside a large card and pointing into it) a thin line runs
 * from one to the other; and about several things, a line to each.
 * @param besideOn The side of the one target the bubble was placed on; null if it wasn't placed beside it.
 * @param reach How close counts as beside (px): as close as a bubble is put when nobody says how close.
 */
export function pointerFor(
  bubble: Rect,
  targets: readonly Rect[],
  besideOn: Exclude<PlacedSide, 'none'> | null,
  reach: number,
): Pointer {
  // (nothing points at a thing the bubble is lying on)
  const clear = targets.filter((target) => overlap(bubble, target) === 0);
  const [target] = clear;
  if (!target) return { kind: 'none' };
  const side = clear.length > 1 ? null : besideOn;
  if (side !== null) {
    const sideways = side === 'right' || side === 'left';
    const distance =
      side === 'right'
        ? Math.abs(bubble.left - (target.left + target.width))
        : side === 'left'
          ? Math.abs(target.left - (bubble.left + bubble.width))
          : side === 'below'
            ? Math.abs(bubble.top - (target.top + target.height))
            : Math.abs(target.top - (bubble.top + bubble.height));
    const level = sideways
      ? target.top < bubble.top + bubble.height && target.top + target.height > bubble.top
      : target.left < bubble.left + bubble.width && target.left + target.width > bubble.left;
    if (distance <= reach && level) {
      // The arrow sits on the edge nearest the thing and slides along it to line up with the thing's middle
      const along = sideways
        ? Math.max(ARROW_INSET, Math.min(target.top + target.height / 2 - bubble.top, bubble.height - ARROW_INSET))
        : Math.max(ARROW_INSET, Math.min(target.left + target.width / 2 - bubble.left, bubble.width - ARROW_INSET));
      const edge = side === 'right' ? 'left' : side === 'left' ? 'right' : side === 'below' ? 'top' : 'bottom';
      return { kind: 'arrow', edge, along };
    }
  }
  return {
    kind: 'lines',
    lines: clear.map((each) => {
      const from = edgePoint(bubble, each);
      const to = edgePoint(each, bubble);
      return { x1: from.x, y1: from.y, x2: to.x, y2: to.y };
    }),
  };
}

/** How close to its one target a bubble counts as beside it (px). */
export function arrowReach(viewWidth: number, viewHeight: number): number {
  return Math.max(22, (Number.parseFloat(STOCK_GAP) * Math.min(viewWidth, viewHeight)) / 100 + 6);
}

/** How far apart the places tried for a parked bubble are (px). */
const PARK_STEP = 12;

/** From `from` towards `to` by `step`, and `to` itself last (the edge of the window is a place too). */
function steps(from: number, to: number, step: number): number[] {
  const all: number[] = [];
  for (let at = from; step > 0 ? at < to : at > to; at += step) all.push(at);
  all.push(to);
  return all;
}

export interface ParkInput {
  /** The bubble's size. */
  width: number;
  height: number;
  viewWidth: number;
  viewHeight: number;
  /**
   * Where it sits by default: its top right corner at this point (under the scenario's menu, at the window's right).
   */
  home: { right: number; top: number };
  /** What it points at, if anything (the menu's Submit): it goes below that, if that leaves everything clear. */
  target: Rect | null;
  gap: number;
  /** Everything it is not to lie over: the cards, the slots, the controls. */
  keepClear: readonly Rect[];
  /**
   * What it is far less to lie over than any of those (what is open and being worked in: a chooser, a window): it
   * goes over the table first.
   */
  mustClear?: readonly Rect[];
}

/** Where a parked bubble goes, and how much of `mustClear` it still lies over there (0: nothing). */
export interface Parking extends Placement {
  over: number;
}

/**
 * Where a parked bubble goes (a message kept on the page to be glanced at, ScenarioGuide.parked): out of the way,
 * over nothing the page needs. With a target, right below it (the arrow up at it), as near its middle as it can be;
 * otherwise, or where that lies over something, the place nearest its home (the top right, under the menu) that lies
 * over nothing, trying places down, leftwards and (as far as the window goes) rightwards; where every place lies over
 * something, the one that lies over the least, lying over the table rather than over `mustClear`. `side` is `below`
 * only for a place right below the target.
 */
export function parkBubble(input: ParkInput): Parking {
  const { width, height, viewWidth, viewHeight, home, target, gap, keepClear } = input;
  const mustClear = input.mustClear ?? [];
  const maxLeft = Math.max(MARGIN, viewWidth - width - MARGIN);
  const maxTop = Math.max(MARGIN, viewHeight - height - MARGIN);
  const clamp = (value: number, most: number) => Math.max(MARGIN, Math.min(value, most));
  const covered = (left: number, top: number, rects: readonly Rect[]) => {
    let area = 0;
    for (const rect of rects) area += overlap({ left, top, width, height }, rect);
    return area;
  };
  const found: { best: (Parking & { cost: number }) | null } = { best: null };
  const beaten = (cost: number) => found.best !== null && found.best.cost <= cost;
  const consider = (left: number, top: number, side: PlacedSide, far: number) => {
    if (beaten(far)) return;
    // (lying over anything costs far more than going a long way off; over what must stay clear, far more again)
    const over = covered(left, top, mustClear);
    const cost = over * 400 + covered(left, top, keepClear) * 4 + far;
    if (!beaten(cost)) found.best = { left, top, side, cost, over };
  };
  if (target) {
    const middle = target.left + target.width / 2;
    const top = clamp(target.top + target.height + gap, maxTop);
    // (the arrow stays on the bubble, clear of its corners)
    for (let left = middle - width + ARROW_INSET * 2; left <= middle - ARROW_INSET * 2; left += PARK_STEP) {
      const at = clamp(left, maxLeft);
      if (middle - at < ARROW_INSET * 2 || at + width - middle < ARROW_INSET * 2) continue;
      consider(at, top, 'below', Math.abs(at + width / 2 - middle) / 8);
    }
  }
  const startLeft = clamp(home.right - width, maxLeft);
  const startTop = clamp(home.top, maxTop);
  // (a step down is dearer than a step left: the top right is out of the way of most tables. A place no nearer than
  // the best found can't beat it, and the places after it in its row, or in the rows below, are further still)
  const far = (left: number, top: number) => 20 + Math.abs(startLeft - left) / 4 + (top - startTop) / 2;
  // (right of home too, as far as the window goes: where what is open comes up to just left of it)
  const rightwards = startLeft < maxLeft ? steps(maxLeft, startLeft + 1, -PARK_STEP) : [];
  for (const top of steps(startTop, maxTop, PARK_STEP)) {
    if (beaten(far(startLeft, top))) break;
    for (const left of rightwards) consider(left, top, 'none', far(left, top));
    for (const left of steps(startLeft, MARGIN, -PARK_STEP)) {
      if (beaten(far(left, top))) break;
      consider(left, top, 'none', far(left, top));
    }
  }
  const best = found.best;
  return best
    ? { left: best.left, top: best.top, side: best.side, over: best.over }
    : { left: startLeft, top: startTop, side: 'none', over: covered(startLeft, startTop, mustClear) };
}
