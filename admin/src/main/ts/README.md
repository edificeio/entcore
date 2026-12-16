# Admin

Angular 14 application, built with [Angular CLI](https://angular.io/cli) and packaged by gulp.

## Development with proxy server

Run `pnpm run dev` for a dev server. Navigate to `http://localhost:4200/`. The app will automatically reload if you change any of the source files.

To connect to a remote server instead of your local springboard, create a `.env` file in this directory with your credentials:

**Option 1 — automatic (recommended):** use [dev-auth-fetcher](https://github.com/edificeio/dev-auth-fetcher) which handles authentication and generates the `.env` automatically.

**Option 2 — manual:** copy `.env.template` to `.env` and fill in `VITE_RECETTE`, `VITE_XSRF_TOKEN` and `VITE_ONE_SESSION_ID`, then run `pnpm run dev`.

## Code scaffolding

Run `ng generate component component-name` to generate a new component. You can also use `ng generate directive|pipe|service|class|guard|interface|enum|module`.

## Build

Run `pnpm run build` to build the project, or `pnpm run build-prod` for a production build (`ng build --configuration production`). Both commands then run `gulp build` to package the result into the module resources.

From the root of entcore, `./build.sh ngWatch` starts the dev server in Docker (port 4200).

## Running unit tests

Run `ng test` to execute the unit tests via [Karma](https://karma-runner.github.io).

## Further help

To get more help on the Angular CLI use `ng help` or go check out the [Angular CLI README](https://github.com/angular/angular-cli/blob/master/README.md).
