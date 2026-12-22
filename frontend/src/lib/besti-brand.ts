/** Use the original team artwork. Version the URL when replacing it to invalidate cached icons. */
export const TEAM_LOGO_SRC = '/brand/besti-acm-logo-v2.png';
export const TEAM_LOGO_SIZE = 895;
export const TEAM_LOGO_ALT = '北京电子科技学院 ACM 校队 Logo';

const teamIcon = { url: TEAM_LOGO_SRC, type: 'image/png', sizes: `${TEAM_LOGO_SIZE}x${TEAM_LOGO_SIZE}` };
export const TEAM_ICONS = {
  icon: [teamIcon],
  apple: [teamIcon],
};
