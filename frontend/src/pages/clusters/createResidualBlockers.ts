import type { JsonValue } from '../../api/apiEnvelope';
import type { CreateResidualBlocker } from './CreateResidualBlockerList';

export function extractCreateResidualBlockers(
  returnMessage: JsonValue,
): CreateResidualBlocker[] {
  if (
    returnMessage === null ||
    typeof returnMessage !== 'object' ||
    Array.isArray(returnMessage) ||
    !Array.isArray(returnMessage.blockers)
  ) {
    return [];
  }

  return returnMessage.blockers.filter(isCreateResidualBlocker);
}

function isCreateResidualBlocker(value: JsonValue): value is CreateResidualBlocker {
  return (
    value !== null &&
    typeof value === 'object' &&
    !Array.isArray(value) &&
    typeof value.kind === 'string' &&
    typeof value.namespace === 'string' &&
    typeof value.name === 'string'
  );
}
