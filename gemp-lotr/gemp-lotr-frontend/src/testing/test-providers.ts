/**
 * Test-only: the providers every spec gets (angular.json, the test target's `providersFile`). The card image table is
 * the small test one, so a spec says which pictures it expects whatever lotrtcg-card-data holds when it runs.
 */
import { Provider } from '@angular/core';
import { CARD_IMAGE_TABLE } from '../core/cards/card-data';
import { TEST_CARD_IMAGES } from './card-images';

const providers: Provider[] = [{ provide: CARD_IMAGE_TABLE, useValue: TEST_CARD_IMAGES }];

export default providers;
