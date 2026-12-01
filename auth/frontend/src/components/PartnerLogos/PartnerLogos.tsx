import type { WayfPartner } from '~/models/wayf';
import './PartnerLogos.css';

interface PartnerLogosProps {
  partners?: WayfPartner[];
  childTheme?: string;
  /** Logo height in px; the CSS default (40px) applies when omitted. */
  logoHeight?: number;
}

export const PartnerLogos = ({
  partners,
  childTheme,
  logoHeight,
}: PartnerLogosProps) => {
  if (!partners?.length || !childTheme) return null;

  return (
    <div className="wayf-partners">
      {partners.map((partner) => {
        const key = partner.logoUrl ?? partner.logo;
        const img = (
          <img
            src={
              partner.logoUrl ?? `/assets/themes/${childTheme}${partner.logo}`
            }
            alt=""
            className="wayf-partners__logo"
            style={logoHeight ? { maxHeight: logoHeight } : undefined}
          />
        );

        return partner.url ? (
          <a
            key={key}
            href={partner.url}
            target="_blank"
            rel="noreferrer"
            className="wayf-partners__link"
          >
            {img}
          </a>
        ) : (
          <span key={key} className="wayf-partners__link">
            {img}
          </span>
        );
      })}
    </div>
  );
};
