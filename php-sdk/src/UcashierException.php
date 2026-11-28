<?php

namespace Ucashier\Sdk;

/**
 * $errorCode: server code (e.g. "100010"), NETWORK_ERROR (result unknown),
 * HTTP_<status> (unexpected response) or INVALID_NOTIFY.
 */
class UcashierException extends \RuntimeException
{
    public $errorCode;
    public $requestId;

    public function __construct(string $errorCode, string $message, string $requestId = '')
    {
        parent::__construct($errorCode . ' ' . $message);
        $this->errorCode = $errorCode;
        $this->requestId = $requestId;
    }
}
