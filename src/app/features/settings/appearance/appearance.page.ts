// SPDX-License-Identifier: GPL-3.0-or-later
import { CommonModule } from '@angular/common';
import { Component, inject } from '@angular/core';
import { IonicModule } from '@ionic/angular/lazy';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';

import {
  ThemePreference,
  ThemeService,
} from '../../../core/theme/theme.service';
import { AriaLabelDirective } from '../../../shared/directives/aria-label.directive';

@Component({
  selector: 'app-appearance',
  templateUrl: './appearance.page.html',
  styleUrls: ['./appearance.page.scss'],
  standalone: true,
  imports: [CommonModule, IonicModule, TranslatePipe, AriaLabelDirective],
})
export class AppearancePage {
  readonly theme = inject(ThemeService);
  private readonly translate = inject(TranslateService);

  async selectTheme(pref: ThemePreference): Promise<void> {
    await this.theme.setPreference(pref);
  }

  /** The name of an option with whether it is the current one, which shows only as a check mark. */
  optionName(name: string, chosen: boolean): string {
    return chosen ? `${name}, ${this.translate.instant('DATETIME.SELECTED')}` : name;
  }
}
