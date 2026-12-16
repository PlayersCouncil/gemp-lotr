import { accountRequest, answerAccount, drawn, setUpAccountPages } from '../../../testing/account-server';
import { sentForm } from '../../../testing/sent-form';

describe('MyCampaignsComponent', () => {
  async function shown() {
    const setup = await setUpAccountPages();
    await setup.harness.navigateByUrl('/account/scenarios');
    answerAccount(setup.backend, '/scenarios/mine', 'scenarios-mine.json');
    await drawn(setup.harness);
    const host = (setup.harness.fixture.nativeElement as HTMLElement).querySelector(
      'gd-account-campaigns',
    ) as HTMLElement;
    return { ...setup, host };
  }

  it('draws each campaign with its scenarios in order, and what can be added to it', async () => {
    const { backend, host } = await shown();
    const campaign = host.querySelector('[data-campaign=basics]') as HTMLElement;
    expect((campaign.querySelector('input[name=campaign-title]') as HTMLInputElement).value).toBe('Basics');
    expect(campaign.querySelector('.gd-account-scenarios__dim')?.textContent).toBe('2 scenarios · tutorials');
    const items = Array.from(campaign.querySelectorAll<HTMLElement>('li'));
    expect(items.map((li) => li.dataset['scenario'])).toEqual(['alice/tutorial-1', 'alice/gone']);
    expect(items[1]?.querySelector('.gd-account-campaigns__name')?.textContent).toBe(
      'alice/gone (a scenario you no longer have)',
    );
    expect((items[0]?.querySelector('[data-action=up]') as HTMLButtonElement).disabled).toBe(true);
    expect((items[1]?.querySelector('[data-action=down]') as HTMLButtonElement).disabled).toBe(true);
    // only the player's other tutorials: not the puzzle, not the file that cannot be read, not what is in it already
    const options = Array.from(campaign.querySelectorAll<HTMLOptionElement>('select[name=add] option'));
    expect(options.map((o) => o.value)).toEqual(['', 'alice/tutorial-2']);
    expect((campaign.querySelector('[data-action=add]') as HTMLButtonElement).disabled).toBe(true);
    backend.match(() => true);
  });

  it('makes, fills, orders, renames and deletes a campaign, each at once on the server', async () => {
    const { backend, harness, host } = await shown();
    const sent = (fields: string) => {
      const request = accountRequest(backend, '/scenarios/mine/campaign', 'POST');
      expect(sentForm(request.request).toString()).toBe(fields);
      request.flush({ ok: true });
    };
    const refreshed = async () => {
      await drawn(harness);
      answerAccount(backend, '/scenarios/mine', 'scenarios-mine.json');
      await drawn(harness);
    };

    const title = host.querySelector('input[name=new-campaign]') as HTMLInputElement;
    title.value = 'Decipher Puzzles';
    title.dispatchEvent(new Event('input'));
    (host.querySelector('[data-action=create-campaign]') as HTMLButtonElement).click();
    sent('op=create&title=Decipher%20Puzzles');
    await refreshed();
    expect(host.ownerDocument.querySelector('.gd-account-scenarios__status')?.textContent?.trim()).toBe('Done.');

    const campaign = () => host.querySelector('[data-campaign=basics]') as HTMLElement;
    const select = campaign().querySelector('select[name=add]') as HTMLSelectElement;
    select.value = 'alice/tutorial-2';
    select.dispatchEvent(new Event('change'));
    await drawn(harness);
    (campaign().querySelector('[data-action=add]') as HTMLButtonElement).click();
    sent('op=add&campaign=basics&id=alice%2Ftutorial-2');
    await refreshed();

    (campaign().querySelector('li [data-action=down]') as HTMLButtonElement).click();
    sent('op=down&campaign=basics&id=alice%2Ftutorial-1');
    await refreshed();

    const name = campaign().querySelector('input[name=campaign-title]') as HTMLInputElement;
    name.value = 'The Basics';
    name.dispatchEvent(new Event('change'));
    sent('op=rename&campaign=basics&title=The%20Basics');
    await refreshed();

    (campaign().querySelector('[data-action=delete-campaign]') as HTMLButtonElement).click();
    await drawn(harness);
    const box = host.ownerDocument.querySelector('dialog.gd-shelf-question') as HTMLDialogElement;
    expect(box.querySelector('h2')?.textContent).toBe('Delete “Basics”?');
    (box.querySelector('[data-action=yes]') as HTMLButtonElement).click();
    sent('op=delete&campaign=basics');
    await refreshed();
  });
});
