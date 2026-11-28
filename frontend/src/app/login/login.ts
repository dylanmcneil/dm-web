import { Component, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormField, FormRoot, form, required } from '@angular/forms/signals';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '../auth.service';
import { notBlank } from '../validators';

@Component({
  imports: [FormField, FormRoot, RouterLink],
  selector: 'app-login',
  styleUrl: './login.scss',
  templateUrl: './login.html',
})
export class Login {
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);

  protected readonly error = signal<string | null>(null);

  private readonly credentials = signal({ username: '', password: '' });
  protected readonly loginForm = form(
    this.credentials,
    (c) => {
      notBlank(c.username);
      required(c.password);
    },
    {
      // Fields are named login.username and login.password
      name: 'login',
      submission: {
        // Only runs once both fields are valid; submitting() is true until it settles
        action: async () => {
          const { username, password } = this.credentials();
          this.error.set(null);
          try {
            await firstValueFrom(this.auth.login(username.trim(), password));
            void this.router.navigateByUrl('/admin');
          } catch (e) {
            this.error.set(loginError((e as HttpErrorResponse).status));
          } finally {
            this.loginForm.password().value.set('');
          }
          return undefined;
        },
      },
    },
  );
}

function loginError(status: number): string {
  switch (status) {
    case 401:
      return 'Wrong username or password.';
    case 429:
      return 'Too many failed attempts. Please wait 15 minutes and try again.';
    default:
      return 'Could not log in. Please try again.';
  }
}
