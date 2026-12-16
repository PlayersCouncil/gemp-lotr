#!/usr/bin/env python3
"""The council's notes, written out to be read by a person.

    python3 scripts/council_notes_readable.py [bot-models/bot-notes/council-notes.json] [out.txt]

The notes file (scripts/council_notes.py writes it; bots/council/Notes.java reads it) is a table of numbers keyed
by blueprint id. This writes the same table with the cards' names, a card at a time: for each thing a bot can do
with the card, how much better or worse than the alternative it came out when councils tried it, in points of
winning chance, and how many times it was tried. Nothing here is read by a bot.
"""
import glob
import json
import os
import re
import sys
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
CARDS = os.path.join(HERE, '..', 'gemp-lotr-cards', 'src', 'main', 'resources', 'cards')
CONTEXT = {'W': 'winning the skirmish', 'L': 'losing the skirmish', 'O': 'about to be overwhelmed (or to overwhelm)'}
SIDE = {'1': 'Free Peoples', '0': 'Shadow'}


def titles():
    """Blueprint id -> "Title, Subtitle", from the card definitions."""
    names, card = {}, re.compile(r'^\s*(\d+_\d+):\s*\{')
    for path in glob.glob(os.path.join(CARDS, '**', '*.hjson'), recursive=True):
        current = None
        for line in open(path, encoding='utf-8'):
            m = card.match(line)
            if m:
                current = m.group(1)
                continue
            m = re.match(r'^\s*(title|subtitle):\s*(.*?)\s*$', line)
            if m and current:
                value = m.group(2).strip('"\'').lstrip('*').strip()
                if m.group(1) == 'title':
                    names.setdefault(current, value)
                elif value and ',' not in names.get(current, ','):
                    names[current] = names[current] + ', ' + value
    # another printing of a card (a promo, an alternate image) goes by the name of the card it is a printing of
    mapping = os.path.join(CARDS, '..', 'blueprintMapping.txt')
    if os.path.exists(mapping):
        for line in open(mapping, encoding='utf-8'):
            parts = line.strip().split(',')
            if len(parts) >= 2 and parts[1] in names:
                names.setdefault(parts[0], names[parts[1]])
    return names


def points(note):
    return '%+6.1f  (%d)' % (100 * note[1], note[0])


def when(phase, mine, context=''):
    text = '%-10s %-12s' % (phase.capitalize(), SIDE.get(mine, mine))
    if context:
        text += ' ' + CONTEXT.get(context[0], context[0]) + (", the Ring-bearer's" if context.endswith('R') else '')
    return text


def write(notes, names, out):
    def name(card):
        return '%s (%s)' % (names.get(card, 'unknown card'), card)

    out.write('What the council has found actions to be worth, card by card\n')
    out.write('Written by scripts/council_notes_readable.py from the notes file (%s sittings). Not read by any bot;\n'
              'write it again when the notes change.\n\n' % format(notes.get('sittings', 0), ','))
    out.write('Each line: what is done, in which phase and as which side, then how it came out against the\n'
              'alternative in points of winning chance (for an action, against passing; for a choice or a card\n'
              'picked, against the average of what was on offer) and, in brackets, how many times it was tried.\n'
              'A bot answers from a note only where it was tried at least five times.\n')

    if notes.get('assign'):
        out.write('\n== Who fights whom (Free Peoples): what each thing about an assignment is worth ==\n')
        for feature, weight in notes['assign'].items():
            out.write('  %-20s %+6.1f\n' % (feature, 100 * weight))

    by_card = defaultdict(list)
    for key, note in notes.get('act', {}).items():
        parts = key.split('|')
        by_card[parts[0]].append((parts[1], parts[2], parts[3], parts[4] if len(parts) > 4 else '', note))
    out.write('\n== An action on any card (what a card tried only a few times leans on) ==\n')
    for verb, phase, mine, context, note in sorted(by_card.pop('*', [])):
        out.write('  %-10s %-60s %s\n' % (verb, when(phase, mine, context), points(note)))
    out.write('\n== Actions, by card ==\n')
    for card in sorted(by_card, key=lambda c: (names.get(c, '~'), c)):
        out.write('\n%s\n' % name(card))
        for verb, phase, mine, context, note in sorted(by_card[card]):
            out.write('  %-10s %-60s %s\n' % (verb, when(phase, mine, context), points(note)))

    out.write('\n== Choices: the question, then each answer ==\n')
    by_question = defaultdict(list)
    for key, note in notes.get('choice', {}).items():
        question, answer, phase, mine = key.rsplit('|', 3)
        by_question[question].append((answer, phase, mine, note))
    for question in sorted(by_question):
        out.write('\n%s\n' % question)
        for answer, phase, mine, note in sorted(by_question[question]):
            out.write('  %-48s %-24s %s\n' % (answer[:48], when(phase, mine), points(note)))

    out.write('\n== Cards picked: the question, then each card ==\n')
    by_question = defaultdict(list)
    for key, note in notes.get('cards', {}).items():
        question, card, phase, mine = key.rsplit('|', 3)
        by_question[question].append((names.get(card, '~'), card, phase, mine, note))
    for question in sorted(by_question):
        out.write('\n%s\n' % question)
        for _, card, phase, mine, note in sorted(by_question[question]):
            out.write('  %-48s %-24s %s\n' % (name(card)[:48], when(phase, mine), points(note)))


def main():
    source = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, '..', 'bot-models', 'bot-notes', 'council-notes.json')
    target = sys.argv[2] if len(sys.argv) > 2 else re.sub(r'\.json$', '', source) + '.txt'
    with open(source, encoding='utf-8') as f:
        notes = json.load(f)
    with open(target, 'w', encoding='utf-8') as out:
        write(notes, titles(), out)
    print('wrote', target)


if __name__ == '__main__':
    main()
