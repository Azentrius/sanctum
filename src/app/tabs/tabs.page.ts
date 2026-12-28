// SPDX-License-Identifier: GPL-3.0-or-later
import { Component } from '@angular/core';
import { IonicModule } from '@ionic/angular/lazy';

/** The start screen and the pages opened from it, in an outlet of their own. */
@Component({
  selector: 'app-tabs',
  templateUrl: './tabs.page.html',
  standalone: true,
  imports: [IonicModule],
})
export class TabsPage {}
