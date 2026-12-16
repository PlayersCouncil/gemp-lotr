import { Component, inject, signal } from '@angular/core';
import * as w from '../../../core/hall/account/account-messages';
import { OwnCampaign } from '../../../core/hall/account/account-models';
import { MyScenarios } from '../../../core/hall/account/my-scenarios.service';
import { firstText } from '../../../core/hall/first-text';

/**
 * My Scenarios' campaigns (MyScenarios): the player's own campaigns, in their order, each with its title to change,
 * ↑ ↓ among the campaigns, Delete, its scenarios in their order (each with ↑ ↓ and Remove) and a choice of the
 * player's scenarios to add; and a new campaign's title with Create. Every change goes to the server at once, which
 * writes the campaign's file (users/<player>/campaigns/<id>.hjson) and answers; the list is then fetched again.
 *
 * DOM contract: `gd-account-campaigns.gd-account-campaigns` holding `h2.gd-account-campaigns__heading`,
 * `p.gd-account-scenarios__help`, `div.gd-account-campaigns__new` (`input[name=new-campaign]`,
 * `button[data-action=create-campaign]`), and a `div.gd-account-campaigns__campaign` per campaign (`data-campaign`: its
 * id) with `div.gd-account-campaigns__head` (`input[name=campaign-title]`, `span.gd-account-scenarios__dim`, buttons
 * `[data-action=campaign-up|campaign-down|delete-campaign]`), `ol.gd-account-campaigns__scenarios` of `li`
 * (`data-scenario`: the scenario's full id; `span.gd-account-campaigns__name`, buttons `[data-action=up|down|remove]`)
 * or `p.gd-account-scenarios__help` (none yet), and `div.gd-account-campaigns__add` (`select[name=add]`,
 * `button[data-action=add]`).
 */
@Component({
  selector: 'gd-account-campaigns',
  // (My Scenarios' own stylesheet: the section is drawn with its buttons, fields and help text)
  styleUrl: './my-scenarios.component.css',
  host: { class: 'gd-account-campaigns' },
  template: `
    <h2 class="gd-account-campaigns__heading">{{ w.CAMPAIGNS_HEADING }}</h2>
    <p class="gd-account-scenarios__help">{{ w.CAMPAIGNS_HELP }}</p>
    <div class="gd-account-campaigns__new">
      <span class="gd-account-scenarios__label">{{ w.NEW_CAMPAIGN_LABEL }}</span>
      <input
        type="text"
        name="new-campaign"
        [attr.maxlength]="w.CAMPAIGN_TITLE_MAX"
        [placeholder]="w.CAMPAIGN_TITLE_PLACEHOLDER"
        [attr.aria-label]="w.CAMPAIGN_TITLE_LABEL"
        [value]="newTitle()"
        (input)="newTitle.set(value($event))"
        (keydown.enter)="create()"
      />
      <button
        type="button"
        class="gd-button gd-account-scenarios__button"
        data-action="create-campaign"
        [title]="w.CREATE_CAMPAIGN_HINT"
        (click)="create()"
      >
        {{ w.CREATE_CAMPAIGN }}
      </button>
    </div>
    @for (campaign of shelf.campaigns(); track campaign.id; let first = $first, last = $last) {
      <div class="gd-account-campaigns__campaign" [attr.data-campaign]="campaign.id">
        <div class="gd-account-campaigns__head">
          <input
            type="text"
            name="campaign-title"
            [attr.maxlength]="w.CAMPAIGN_TITLE_MAX"
            [attr.aria-label]="w.CAMPAIGN_TITLE_LABEL"
            [title]="w.CAMPAIGN_RENAME_HINT"
            [value]="campaign.title"
            (keydown.enter)="blur($event)"
            (change)="shelf.renameCampaign(campaign, value($event))"
          />
          <span class="gd-account-scenarios__dim">{{ w.campaignKind(campaign.kind, campaign.scenarios.length) }}</span>
          <span class="gd-account-scenarios__gap"></span>
          <span class="gd-account-scenarios__buttons">
            <button
              type="button"
              class="gd-button gd-account-scenarios__button"
              data-action="campaign-up"
              [title]="w.CAMPAIGN_UP_HINT"
              [disabled]="first"
              (click)="shelf.moveCampaign(campaign, -1)"
            >
              {{ w.MOVE_UP }}
            </button>
            <button
              type="button"
              class="gd-button gd-account-scenarios__button"
              data-action="campaign-down"
              [title]="w.CAMPAIGN_DOWN_HINT"
              [disabled]="last"
              (click)="shelf.moveCampaign(campaign, 1)"
            >
              {{ w.MOVE_DOWN }}
            </button>
            <button
              type="button"
              class="gd-button gd-account-scenarios__button"
              data-action="delete-campaign"
              data-danger
              [title]="w.DELETE_CAMPAIGN_HINT"
              (click)="shelf.deleteCampaign(campaign)"
            >
              {{ w.DELETE }}
            </button>
          </span>
        </div>
        @if (campaign.scenarios.length === 0) {
          <p class="gd-account-scenarios__help">{{ w.CAMPAIGN_EMPTY }}</p>
        } @else {
          <ol class="gd-account-campaigns__scenarios">
            @for (scenario of campaign.scenarios; track scenario.id; let firstOne = $first, lastOne = $last) {
              <li [attr.data-scenario]="scenario.id">
                <span class="gd-account-campaigns__name">{{ name(scenario) }}</span>
                <span class="gd-account-scenarios__buttons">
                  <button
                    type="button"
                    class="gd-button gd-account-scenarios__button"
                    data-action="up"
                    [title]="w.SCENARIO_UP_HINT"
                    [disabled]="firstOne"
                    (click)="shelf.moveInCampaign(campaign, scenario.id, -1)"
                  >
                    {{ w.MOVE_UP }}
                  </button>
                  <button
                    type="button"
                    class="gd-button gd-account-scenarios__button"
                    data-action="down"
                    [title]="w.SCENARIO_DOWN_HINT"
                    [disabled]="lastOne"
                    (click)="shelf.moveInCampaign(campaign, scenario.id, 1)"
                  >
                    {{ w.MOVE_DOWN }}
                  </button>
                  <button
                    type="button"
                    class="gd-button gd-account-scenarios__button"
                    data-action="remove"
                    [title]="w.REMOVE_FROM_CAMPAIGN_HINT"
                    (click)="shelf.removeFromCampaign(campaign, scenario.id)"
                  >
                    {{ w.REMOVE_FROM_CAMPAIGN }}
                  </button>
                </span>
              </li>
            }
          </ol>
        }
        @let addable = shelf.addable(campaign);
        <div class="gd-account-campaigns__add">
          <select
            name="add"
            [attr.aria-label]="w.ADD_TO_CAMPAIGN_LABEL"
            [disabled]="addable.length === 0"
            (change)="chosen.set({ campaign: campaign.id, id: value($event) })"
          >
            <option value="" [selected]="chosenFor(campaign) === ''">
              {{ addable.length === 0 ? w.NONE_TO_ADD : w.ADD_CHOOSE }}
            </option>
            @for (scenario of addable; track scenario.fullId) {
              <option [value]="scenario.fullId" [selected]="chosenFor(campaign) === scenario.fullId">
                {{ title(scenario.title, scenario.path) }}
              </option>
            }
          </select>
          <button
            type="button"
            class="gd-button gd-account-scenarios__button"
            data-action="add"
            [title]="w.ADD_TO_CAMPAIGN_HINT"
            [disabled]="chosenFor(campaign) === ''"
            (click)="add(campaign)"
          >
            {{ w.ADD_TO_CAMPAIGN }}
          </button>
        </div>
      </div>
    }
  `,
})
export class MyCampaignsComponent {
  protected readonly shelf = inject(MyScenarios);
  protected readonly w = w;
  protected readonly newTitle = signal('');
  /** The scenario chosen in a campaign's Add list (one campaign's at a time). */
  protected readonly chosen = signal<{ campaign: string; id: string } | null>(null);

  protected value(event: Event): string {
    return (event.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected blur(event: Event): void {
    (event.target as HTMLInputElement).blur();
  }

  protected name(scenario: OwnCampaign['scenarios'][number]): string {
    return scenario.title ?? `${scenario.id} ${w.NO_SUCH_SCENARIO}`;
  }

  protected title(title: string | null, path: string): string {
    return firstText(title, path);
  }

  protected chosenFor(campaign: OwnCampaign): string {
    const chosen = this.chosen();
    return chosen !== null && chosen.campaign === campaign.id ? chosen.id : '';
  }

  protected async create(): Promise<void> {
    if (await this.shelf.createCampaign(this.newTitle())) {
      this.newTitle.set('');
    }
  }

  protected async add(campaign: OwnCampaign): Promise<void> {
    const id = this.chosenFor(campaign);
    if (id !== '') {
      this.chosen.set(null);
      await this.shelf.addToCampaign(campaign, id);
    }
  }
}
