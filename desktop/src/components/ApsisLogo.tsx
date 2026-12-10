import React from "react";

export const ApsisLogo: React.FC<{ size?: number }> = ({ size = 20 }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
    <defs>
      <linearGradient id="apsisFront" x1="12" y1="3" x2="12" y2="21" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stopColor="#60A5FA" />
        <stop offset="52%" stopColor="#818CF8" />
        <stop offset="100%" stopColor="#38BDF8" />
      </linearGradient>
      <linearGradient id="apsisRibbon" x1="5" y1="16" x2="18" y2="10" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stopColor="#38BDF8" />
        <stop offset="100%" stopColor="#C084FC" />
      </linearGradient>
      <linearGradient id="apsisStar" x1="16" y1="5" x2="22" y2="11" gradientUnits="userSpaceOnUse">
        <stop offset="0%" stopColor="#FF7EB6" />
        <stop offset="55%" stopColor="#C084FC" />
        <stop offset="100%" stopColor="#60B5FF" />
      </linearGradient>
    </defs>
    <path
      fill="url(#apsisFront)"
      d="M12 4.68L14.03 8.78L8.91 10.93ZM6.97 14.84L4.68 19.48H8.44L11.65 12.59ZM12.23 12.34L15.56 19.48H19.32L15.2 11.16Z"
    />
    <path
      stroke="url(#apsisRibbon)"
      strokeWidth="1.5"
      strokeLinecap="round"
      d="M6 13.87L17.36 9.02"
    />
    <path
      fill="url(#apsisStar)"
      d="M19.48 5.22C19.91 7.59 19.91 7.59 22.28 8.02C19.91 8.45 19.91 8.45 19.48 10.82C19.05 8.45 19.05 8.45 16.68 8.02C19.05 7.59 19.05 7.59 19.48 5.22Z"
    />
  </svg>
);
