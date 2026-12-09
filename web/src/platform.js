// What differs between the site and the Windows app. The site leaves everything as is;
// desktop/ui/setup.js fills these in before main.js loads (the app bundles the same sources).
export const P = {
  desktop: false,
  /** the Firebase web config */
  config: async () => (await fetch('/__/firebase/init.json')).json(),
  /** Google sign-in; null = popup on this page */
  signIn: null,
  /** a reminder rang: ({ id, noteId, title, body, sticky, color }) → true when shown natively */
  ring: null,
  /** extra rows in a note's menu: (n, row) → [elements] */
  noteRows: [],
  /** extra settings sections: () → [elements] */
  settings: [],
  /** S changed (notes / cats / reminders) */
  onChange: [],
};
