import { parseXml } from '../api/xml';
import { readServerResponse, readServerXml } from '../../testing/files';
import { parseChat, parseIgnored, parseIgnoreResult, parseIncognito } from './chat-parsers';
import { parseJson } from '../api/json';

describe('chat parsers', () => {
  it('reads the messages (server markup as text) and the user list', () => {
    const chat = parseChat(readServerXml('chat.xml'))!;
    expect(chat.room).toBe('Game Hall');
    expect(chat.messages.map((m) => m.from)).toEqual([
      'System',
      'bob',
      'carol',
      'TournamentSystemTo:alice;dave',
      'System',
    ]);
    expect(chat.messages[1]).toEqual({
      from: 'bob',
      date: 1794232860000,
      system: false,
      html: '<p>hi @alice, see <a href="https://wiki.lotrtcgpc.net" target="_blank">https://wiki.lotrtcgpc.net</a></p>',
    });
    expect(chat.users).toEqual([
      { name: 'alice', role: null, self: true, incognito: false },
      { name: 'bob', role: 'admin', self: false, incognito: false },
      { name: 'carol', role: null, self: false, incognito: false },
      { name: 'dave', role: 'leagueAdmin', self: false, incognito: false },
    ]);
  });

  it('understands the old "* " admin prefix, and gives null for another root', () => {
    expect(parseChat(parseXml('<chat><user>* boss</user></chat>'))!.users[0]).toMatchObject({
      name: 'boss',
      role: 'admin',
    });
    expect(parseChat(parseXml('<hall/>'))).toBeNull();
  });

  it("reads the game page's rooms the same way (ChatRoom): roles from the old marks, no date as null", () => {
    expect(
      parseChat(
        parseXml(
          '<chat><message from="System" date="5">alice joined</message><message from="bob">hi &lt;b&gt;</message>' +
            '<user role="admin" self="true">alice</user><user>* carol</user><user>+ dave</user>' +
            '<user incognito="true">eve</user></chat>',
        ),
      ),
    ).toEqual({
      room: '',
      messages: [
        { from: 'System', html: 'alice joined', date: 5, system: true },
        { from: 'bob', html: 'hi <b>', date: null, system: false },
      ],
      users: [
        { name: 'alice', role: 'admin', self: true, incognito: false },
        { name: 'carol', role: 'admin', self: false, incognito: false },
        { name: 'dave', role: 'leagueAdmin', self: false, incognito: false },
        { name: 'eve', role: null, self: false, incognito: true },
      ],
    });
    expect(parseChat(parseXml('<chat><message>no sender</message></chat>'))?.messages[0]?.from).toBe('');
  });

  it('reads a room the viewer only reads (a scripted game watched); any other room is one to talk in', () => {
    expect(parseChat(parseXml('<chat roomName="Game7" canPost="false"/>'))?.canPost).toBe(false);
    expect(parseChat(parseXml('<chat roomName="Game7"/>'))?.canPost).toBeUndefined();
    expect(parseChat(parseXml('<chat roomName="Game7" canPost="true"/>'))?.canPost).toBeUndefined();
  });

  it('reads the ignore list and the answers of ignoring and going incognito', () => {
    expect(parseIgnored(parseJson(readServerResponse('ignores.json')))).toEqual(['Carol']);
    expect(parseIgnored(null)).toEqual([]);
    expect(parseIgnoreResult(parseJson(readServerResponse('ignore-added.json')))).toEqual({
      message: 'erin is now ignored.',
      ignored: ['Carol', 'erin'],
      changed: true,
      error: false,
    });
    expect(parseIgnoreResult(parseJson(readServerResponse('ignore-refused.json')))).toEqual({
      message: "There is no player called 'nobody'.",
      ignored: ['Carol', 'erin'],
      changed: false,
      error: true,
    });
    expect(parseIgnoreResult({})).toEqual({ message: null, ignored: null, changed: false, error: false });
    expect(parseIncognito({ inRoom: true, incognito: true })).toBe(true);
    expect(parseIncognito({})).toBeNull();
  });
});
