import { Component, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';
import { ChangelogService, Release } from '../changelog.service';

@Component({
  imports: [DatePipe],
  selector: 'app-changelog',
  styleUrl: './changelog.scss',
  templateUrl: './changelog.html',
})
export class Changelog {
  /** undefined while loading, null if it failed. */
  protected readonly releases = toSignal<Release[] | null>(
    inject(ChangelogService)
      .list()
      .pipe(catchError(() => of(null))),
  );
}
