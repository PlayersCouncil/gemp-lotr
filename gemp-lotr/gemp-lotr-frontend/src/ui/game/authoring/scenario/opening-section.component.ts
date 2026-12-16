import { Component } from '@angular/core';
import { MessageHost } from '../step/message-host';
import { MessageListComponent } from '../step/message-list.component';
import { OpeningEditor } from './opening-editor';

/**
 * The Scenario tab's "Opening": what the scenario is, read over the board before anything is asked (a puzzle before
 * its cards are chosen, anything else as its game begins), and again from Briefing in the scenario's menu. Its
 * messages are edited with the Step tab's message editor (gd-author-messages, on OpeningEditor): added, written,
 * moved, taken out, each put on the table while the author is in it.
 *
 * DOM contract: `section.gd-author-scenario__section[data-section=opening]` with `h3.gd-author-scenario__heading`,
 * `p.gd-author-note` and `gd-author-messages` (its fields' `data-field` messages.N.text and the like).
 */
@Component({
  selector: 'gd-game-author-scenario-opening',
  imports: [MessageListComponent],
  providers: [OpeningEditor, { provide: MessageHost, useExisting: OpeningEditor }],
  template: `
    <section class="gd-author-scenario__section" data-section="opening">
      <h3 class="gd-author-scenario__heading">Opening</h3>
      <p class="gd-author-note">
        Read over the board before anything is asked: what the scenario is, and last what the player is to do. Shown by
        itself each time a player comes to the scenario, and again from Briefing in the scenario's menu.
      </p>
      <gd-author-messages path="messages" />
    </section>
  `,
})
export class OpeningSectionComponent {}
