import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';
import { AdminService, Journey } from '../admin.service';
import { AdminTabs } from './admin-tabs';
import { CountryNamePipe } from './country-name';
import { duration } from './journey-steps';

/** Recent visits, each a link to the path it took through the site. */
@Component({
  imports: [AdminTabs, CountryNamePipe, DatePipe, RouterLink],
  selector: 'app-journeys',
  styleUrls: ['./admin.scss', './journeys.scss'],
  templateUrl: './journeys.html',
})
export class Journeys implements OnInit {
  private readonly admin = inject(AdminService);

  protected readonly spans = [1, 7, 30, 90];
  protected readonly days = signal(7);
  protected readonly journeys = signal<Journey[] | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly duration = duration;
  /** A newer load cancels an older one, so a late answer cannot overwrite it. */
  private load: Subscription | null = null;

  ngOnInit(): void {
    this.reload();
  }

  protected setDays(days: string): void {
    this.days.set(Number(days));
    this.reload();
  }

  protected reload(): void {
    this.load?.unsubscribe();
    this.load = this.admin.journeys(this.days()).subscribe({
      next: (j) => {
        this.journeys.set(j);
        this.error.set(null);
      },
      error: () => this.error.set('Could not load journeys.'),
    });
  }

  protected length(j: Journey): number {
    return Date.parse(j.end) - Date.parse(j.start);
  }
}
