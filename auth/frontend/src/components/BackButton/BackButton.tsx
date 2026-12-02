import { IconRafterLeft } from '@edifice.io/react/icons';
import { useTranslation } from 'react-i18next';
import './BackButton.css';

interface BackButtonProps {
  onClick: () => void;
}

export const BackButton = ({ onClick }: BackButtonProps) => {
  const { t } = useTranslation('auth');

  return (
    <button
      type="button"
      className="wayf-back-btn"
      onClick={onClick}
      data-testid="wayf-button-back"
    >
      <IconRafterLeft aria-hidden="true" width={20} height={20} />
      <span>{t('wayf.link.back') || 'Retour'}</span>
    </button>
  );
};
