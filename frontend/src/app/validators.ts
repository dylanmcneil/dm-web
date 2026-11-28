import {
  PathKind,
  SchemaPath,
  SchemaPathRules,
  requiredError,
  validate,
} from '@angular/forms/signals';

/**
 * Like Signal Forms' `required()`, but whitespace alone does not count, matching the server's
 * `@NotBlank`. Fails with the same `required` error kind.
 */
export function notBlank<TPathKind extends PathKind = PathKind.Root>(
  path: SchemaPath<string, SchemaPathRules.Supported, TPathKind>,
): void {
  validate(path, ({ value }) => (value().trim() ? undefined : requiredError()));
}
