import { Button, Heading, Layout } from '@edifice.io/react';
import { useNavigate, useRouteError } from 'react-router-dom';
import { useI18n } from '~/hooks/useI18n';

export const PageError = () => {
  const error = useRouteError();
  const navigate = useNavigate();
  const { t, common_t } = useI18n();
  console.error(error);

  return (
    <Layout>
      <div className="d-flex flex-column gap-16 align-items-center mt-64">
        <Heading level="h2" headingStyle="h2" className="text-secondary">
          {common_t('oops')}
        </Heading>
        <div className="text">{t('conversation.notfound.or.unauthorized')}</div>
        <Button color="primary" onClick={() => navigate(-1)}>
          {common_t('back')}
        </Button>
      </div>
    </Layout>
  );
};
