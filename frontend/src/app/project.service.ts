import { httpResource } from '@angular/common/http';
import { Injectable } from '@angular/core';

/** A public GitHub repo, as /api/projects returns it (fetched and cached by the server). */
export interface Project {
  name: string;
  description: string | null;
  url: string;
  language: string | null;
  stars: number;
  pushedAt: string | null;
}

@Injectable({ providedIn: 'root' })
export class ProjectService {
  /** A resource, so call it from an injection context such as a component field initializer. */
  list() {
    return httpResource<Project[]>(() => '/api/projects');
  }
}
