/** @type {import('tailwindcss').Config} */
module.exports = {
  content: ["./src/**/*.{html,ts}"],
  theme: {
    extend: {
      colors: {
        'lhr-bg':         '#0d1117',
        'lhr-sidebar':    '#161b2e',
        'lhr-card':       '#1c2333',
        'lhr-border':     '#2a3349',
        'lhr-primary':    '#4f8ef7',
        'lhr-primary-dk': '#3a7ae0',
        'lhr-teal':       '#00d4b4',
        'lhr-text':       '#e6edf3',
        'lhr-muted':      '#8b949e',
        'lhr-user-bubble':'#1f6feb',
      },
      fontFamily: {
        sans: ['Inter', 'system-ui', 'sans-serif'],
      },
    },
  },
  plugins: [],
};
